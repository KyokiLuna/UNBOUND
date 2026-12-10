package dev.kyoki.unbound.worldgen;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import com.mojang.serialization.Codec;
import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.spatial.VerticalTerrain;
import java.math.BigInteger;
import java.util.AbstractList;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.AbstractExecutorService;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.LongFunction;
import java.util.function.LongPredicate;
import java.util.function.Supplier;
import net.minecraft.block.BlockState;
import net.minecraft.entity.Entity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtList;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtOps;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.structure.StructureContext;
import net.minecraft.structure.StructurePiecesList;
import net.minecraft.structure.StructureStart;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockBox;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.ChunkRegion;
import net.minecraft.world.HeightLimitView;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.world.biome.GenerationSettings;
import net.minecraft.world.biome.source.BiomeCoords;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.chunk.PalettedContainer;
import net.minecraft.world.chunk.ReadableContainer;
import net.minecraft.world.chunk.UpgradeData;
import net.minecraft.world.gen.GenerationStep;
import net.minecraft.world.gen.chunk.Blender;
import net.minecraft.world.gen.structure.Structure;

/**
 * Canonical fresh CARVERS data for one immutable frame. All chunks are private; the live world's chunk manager is never
 * asked for a chunk. Stages follow ChunkStatus.java:47-90, omitting cacheStructures (publication) and stopping before FEATURES.
 */
public final class GenerationRawSource {
    private static final ThreadLocal<Integer> DEPTH = ThreadLocal.withInitial(() -> 0);
    private static final ExecutorService DIRECT = new AbstractExecutorService() {
        @Override public void execute(Runnable command) { command.run(); }
        @Override public void shutdown() { throw new UnsupportedOperationException("Borrowed inline executor"); }
        @Override public List<Runnable> shutdownNow() { throw new UnsupportedOperationException("Borrowed inline executor"); }
        @Override public boolean isShutdown() { return false; }
        @Override public boolean isTerminated() { return false; }
        @Override public boolean awaitTermination(long timeout, TimeUnit unit) { return false; }
    };
    private final LogicalChunkGenerator generator;
    private final ServerWorld world;
    private final GenerationContext context;
    private final Registry<Biome> biomes;
    private final StructureContext structures;
    private final HeightLimitView height;
    private final GenerationHeaderSections headerSections;
    private final boolean generateStructures;
    private final boolean rememberNative;
    private final boolean nativeRawBiomePalettes;
    private final boolean nativeFeatures;
    private final GenerationStageWork stages;
    private final LongFunction<GenerationChunkSnapshot> retainedCenters;
    private final DerivedGenerationStore store;
    private final GenerationDemandPins demand;
    private static final long STAGE_CACHE_BYTES = 32L << 20;
    // Charge one immutable capture to the existing CARVERS budget.
    private static final long NATIVE_TABLE_RESERVE = 64L << 10;
    private static final long NATIVE_WAIT_MS = 30;
    private final boolean nativeBaseNoise;
    private final ConcurrentHashMap<Long, CompletableFuture<Void>> nativeNoiseAttempts = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, NativeNoiseOffer> nativeNoiseOffers = new ConcurrentHashMap<>();
    private NativeBaseNoiseHost.Tables nativeTables;
    private boolean capturedNativeTables;
    private volatile boolean nativeTablesRejected;
    // Keep the existing entry ceilings; bytes add a second bound, never generation input or native admission.
    private final GenerationPayloadCache<Long, Starts> starts = new GenerationPayloadCache<>(4096, STAGE_CACHE_BYTES, Starts::retainedBytes);
    private final GenerationPayloadCache<Long, Biomes> biomeData = new GenerationPayloadCache<>(64, STAGE_CACHE_BYTES, Biomes::retainedBytes);
    private final GenerationPayloadCache<Long, GenerationChunkSnapshot> raw;

    public GenerationRawSource(LogicalChunkGenerator generator, ServerWorld world, GenerationContext context) {
        this(generator, world, context, new GenerationStageWork());
    }

    GenerationRawSource(LogicalChunkGenerator generator, ServerWorld world, GenerationContext context, GenerationStageWork stages) {
        this(generator, world, context, stages, ignored -> null);
    }

    GenerationRawSource(LogicalChunkGenerator generator, ServerWorld world, GenerationContext context,
                        GenerationStageWork stages, LongFunction<GenerationChunkSnapshot> retainedCenters) {
        this(generator, world, context, stages, retainedCenters, null);
    }

    GenerationRawSource(LogicalChunkGenerator generator, ServerWorld world, GenerationContext context,
                        GenerationStageWork stages, LongFunction<GenerationChunkSnapshot> retainedCenters,
                        DerivedGenerationStore store) {
        this(generator, world, context, stages, retainedCenters, store, null);
    }

    GenerationRawSource(LogicalChunkGenerator generator, ServerWorld world, GenerationContext context,
                        GenerationStageWork stages, LongFunction<GenerationChunkSnapshot> retainedCenters,
                        DerivedGenerationStore store, GenerationDemandPins demand) {
        this.generator = Objects.requireNonNull(generator);
        this.world = Objects.requireNonNull(world);
        this.stages = Objects.requireNonNull(stages);
        this.retainedCenters = Objects.requireNonNull(retainedCenters);
        this.store = store;
        Objects.requireNonNull(context);
        this.context = context.frame().originYBlocks().signum() == 0 ? context
                : generator.context(new FrameState(context.frame().origin(), BigInteger.ZERO));
        if (context.generator() != generator) throw new IllegalArgumentException("Raw source context belongs to another generator");
        this.biomes = world.getRegistryManager().get(RegistryKeys.BIOME);
        this.structures = StructureContext.from(world);
        this.height = generator.generationBand();
        this.headerSections = new GenerationHeaderSections(height, biomes);
        var settings = generator.settings().value();
        this.nativeRawBiomePalettes = NativeStructureMetadata.supportsRawBiomePalettes(settings, biomes);
        var biomeSource = generator.getBiomeSource().getClass();
        boolean nativeBiomes = biomeSource == net.minecraft.world.biome.source.MultiNoiseBiomeSource.class
                || biomeSource == net.minecraft.world.biome.source.FixedBiomeSource.class
                || biomeSource == LogicalEndBiomeSource.class;
        this.nativeFeatures = NativeStructureMetadata.supports(world.getRegistryManager());
        this.demand = demand != null && store != null && nativeBiomes && nativeRawBiomePalettes && nativeFeatures ? demand : null;
        this.nativeBaseNoise = this.demand != null && NativeBaseNoiseHost.supportedProfile(generator.verticalProfile())
                && GpuTerrainQueue.nativeEnabled();
        long rawBytes = STAGE_CACHE_BYTES - (nativeBaseNoise ? NATIVE_TABLE_RESERVE : 0);
        this.raw = new GenerationPayloadCache<>(64, rawBytes, GenerationChunkSnapshot::retainedBytes);
        this.rememberNative = context.frame().originYBlocks().signum() == 0
                && world.getBottomY() == height.getBottomY() && world.getHeight() == height.getHeight();
        this.generateStructures = world.getServer().getSaveProperties().getGeneratorOptions().shouldGenerateStructures();
    }

    public GenerationContext context() { return context; }

    /** Used by the existing NoiseExecutorMixin: vanilla ignores its supplied executor for biome/noise suppliers. */
    public static boolean active() { return DEPTH.get() != 0; }
    public static ExecutorService directExecutor() { return DIRECT; }

    static <T> T isolated(Supplier<T> action) {
        int previous = DEPTH.get();
        DEPTH.set(Math.incrementExact(previous));
        try { return action.get(); }
        // Keep the worker's empty slot. Repeated remove/get cycles resize and clean the
        // thread-local map while native density samplers query their own scopes.
        finally { DEPTH.set(previous); }
    }

    private <T> T scoped(Supplier<T> action) {
        return context.withPhysicalY(() -> context.call(() -> isolated(action)));
    }

    public void remember(int cx, int cz, GenerationChunkSnapshot snapshot) {
        if (!snapshot.pos().equals(new ChunkPos(cx, cz))) throw new IllegalArgumentException("Raw snapshot has another chunk position");
        if (rememberNative) raw.put(ChunkPos.toLong(cx, cz), snapshot);
    }

    /** Every caller gets independently cloned structure pieces, never a mutable cached start. */
    public ProtoChunk structures(int cx, int cz) {
        return scoped(() -> starts(cx, cz).instantiate());
    }

    /** Native references only; public projection must never scan an incomplete public region. */
    void projectStructureReferences(GenerationContext actual, Chunk target) {
        if (actual.generator() != generator || !actual.frame().origin().equals(context.frame().origin()))
            throw new IllegalArgumentException("Structure references belong to another source scope");
        Map<Structure, it.unimi.dsi.fastutil.longs.LongSet> copied = new HashMap<>();
        if (generator.nativeStratum().physicalBand(actual.frame().verticalOrigin(), target.getBottomY(), target.getTopY()).isPresent())
            scoped(() -> {
                biomes(target.getPos().x, target.getPos().z).references.forEach((structure, refs) -> copied.put(structure, new LongOpenHashSet(refs)));
                return null;
            });
        target.setStructureReferences(copied);
    }

    /** Complete public biome data without promoting the private source beyond BIOMES. */
    void populateBiomes(GenerationContext actual, Chunk target) {
        if (actual.generator() != generator || !actual.frame().origin().equals(context.frame().origin()))
            throw new IllegalArgumentException("Biome projection belongs to another source scope");
        if (generator.nativeStratum().physicalBand(actual.frame().verticalOrigin(), target.getBottomY(), target.getTopY()).isEmpty()) {
            BiomeSnapshot.fillVoid(target, biomes);
            return;
        }
        scoped(() -> {
            var known = raw.get(target.getPos().toLong());
            if (known != null) known.projectBiomesTo(target, Math.negateExact(actual.yOffset()));
            else biomes(target.getPos().x, target.getPos().z).data.projectTo(target, Math.negateExact(actual.yOffset()), biomes);
            return null;
        });
    }

    /** The genuine projected NOISE root may wait for an optional result without holding a native worker. */
    CompletableFuture<Chunk> prepareOwnNoise(Chunk recipient, Executor worker) {
        var pos = recipient.getPos();
        long key = pos.toLong();
        if (!nativeBaseNoise || nativeTablesRejected) return CompletableFuture.supplyAsync(() -> {
            snapshot(pos.x, pos.z);
            return recipient;
        }, worker);
        if (cachedSnapshot(key) != null) return CompletableFuture.completedFuture(recipient);

        var finished = new CompletableFuture<Void>();
        var existing = nativeNoiseAttempts.putIfAbsent(key, finished);
        if (existing != null) return existing.thenApply(ignored -> recipient);

        NativeNoiseOffer offer;
        try {
            offer = reserveNativeNoise(pos, true);
        } catch (RuntimeException | Error failure) {
            nativeNoiseAttempts.remove(key, finished);
            finished.completeExceptionally(failure);
            throw failure;
        }
        var hardware = offer == null ? null : offer.startUpload();
        // A public request may join an existing private upload, with the same
        // asynchronous 30 ms ceiling. A late result never blocks the native source.
        CompletableFuture<Void> ready = hardware == null ? CompletableFuture.completedFuture(null)
                : hardware.copy().completeOnTimeout(null, NATIVE_WAIT_MS, TimeUnit.MILLISECONDS)
                        .handle((grid, failure) -> null);
        ready.thenRunAsync(() -> snapshot(pos.x, pos.z), worker).whenComplete((ignored, failure) -> {
            if (offer != null) offer.closePublic();
            nativeNoiseAttempts.remove(key, finished);
            if (failure == null) finished.complete(null);
            else finished.completeExceptionally(failure);
        });
        // Canceling a recipient must not release a lease ahead of the actual worker.
        return finished.thenApply(ignored -> recipient);
    }

    interface MergeNoise extends AutoCloseable {
        @Override void close();
    }

    /** Only the already-elected, uncached MERGED build can advertise its fixed recipe inputs. */
    MergeNoise prepareMergeNoise(int cx, int cz, LongPredicate missingRecipe) {
        if (!nativeBaseNoise || nativeTablesRejected) return EMPTY_MERGE_NOISE;
        var leases = new ArrayList<NativeNoiseOffer>(9);
        try {
            for (int z = cz - 1; z <= cz + 1; z++) for (int x = cx - 1; x <= cx + 1; x++) {
                var pos = new ChunkPos(x, z);
                if ((x != cx || z != cz) && !missingRecipe.test(pos.toLong())) continue;
                var offer = reserveNativeNoise(pos, false);
                if (offer != null) {
                    leases.add(offer);
                    offer.startUpload();
                }
            }
        } catch (RuntimeException | Error failure) {
            leases.forEach(NativeNoiseOffer::closePrivate);
            throw failure;
        }
        return leases.isEmpty() ? EMPTY_MERGE_NOISE : () -> leases.forEach(NativeNoiseOffer::closePrivate);
    }

    private static final MergeNoise EMPTY_MERGE_NOISE = () -> { };

    private NativeNoiseOffer reserveNativeNoise(ChunkPos pos, boolean publicOwner) {
        long key = pos.toLong();
        var known = nativeNoiseOffers.get(key);
        if (known != null) return publicOwner && known.holdPublic() ? known : null;
        if (nativeTablesRejected) return null;
        // These are advisory misses. The actual stage rechecks both caches and
        // takes at most one ready grid after acquiring the cold source.
        if (cachedSnapshot(key) != null || stages.running(GenerationStageWork.Stage.CARVERS, key)) return null;
        var offer = new NativeNoiseOffer(pos, publicOwner);
        known = nativeNoiseOffers.putIfAbsent(key, offer);
        if (known == null) return offer;
        return publicOwner && known.holdPublic() ? known : null;
    }

    private synchronized NativeBaseNoiseHost.Tables nativeTables() {
        if (!capturedNativeTables) {
            // Run on the existing compute worker. Negative results are memoized for this source too.
            var captured = NativeBaseNoiseHost.capture(context);
            if (captured != null && GenerationPayloadCache.entryBytes(captured.packedBytes()) <= NATIVE_TABLE_RESERVE)
                nativeTables = captured;
            nativeTablesRejected = nativeTables == null;
            capturedNativeTables = true;
        }
        return nativeTables;
    }

    /** One upload per exact repository column. Release credit only after its actual consumer is done. */
    private final class NativeNoiseOffer {
        private final ChunkPos pos;
        private final CompletableFuture<Void> consumed = new CompletableFuture<>();
        private CompletableFuture<NativeBaseNoiseHost.Grid> hardware;
        private boolean publicOwner, privateOwner, started, reading, retired;

        NativeNoiseOffer(ChunkPos pos, boolean publicOwner) {
            this.pos = pos;
            this.publicOwner = publicOwner;
            this.privateOwner = !publicOwner;
        }

        synchronized boolean holdPublic() {
            if (retired) return false;
            publicOwner = true;
            return true;
        }

        synchronized CompletableFuture<NativeBaseNoiseHost.Grid> startUpload() {
            if (retired) return null;
            if (!started) {
                started = true;
                var drained = new CompletableFuture<Void>();
                try {
                    hardware = GpuTerrainQueue.sampleNative(world.getServer(),
                            () -> cachedSnapshot(pos.toLong()) == null ? nativeTables() : null,
                            context, pos, consumed, drained);
                } catch (RuntimeException | LinkageError unavailable) {
                    // Failed accelerator admission leaves the original native source intact.
                }
                if (hardware == null) retire();
                else drained.thenRun(() -> nativeNoiseOffers.remove(pos.toLong(), this));
            }
            return hardware;
        }

        synchronized NativeBaseNoiseHost.Grid takeReadyOrCancel() {
            if (retired || reading) return null;
            NativeBaseNoiseHost.Grid ready = null;
            if (hardware != null) {
                try { ready = hardware.getNow(null); }
                catch (CompletionException | CancellationException unavailable) { }
            }
            if (ready == null) retire();  // A nested source never waits.
            else reading = true;
            return ready;
        }

        synchronized void finishNoise() {
            reading = false;
            retire();
        }

        synchronized void closePrivate() {
            privateOwner = false;
            if (!publicOwner && !reading) retire();
        }

        synchronized void closePublic() {
            publicOwner = false;
            if (!privateOwner && !reading) retire();
        }

        private void retire() {
            if (retired) return;
            retired = true;
            var request = hardware;
            hardware = null;
            if (request == null) nativeNoiseOffers.remove(pos.toLong(), this);
            // Cancellation can complete the delivery before the Vulkan fence. Keep the
            // retired key reserved until the existing queue confirms its permit release.
            else request.cancel(false);
            consumed.complete(null);
        }
    }

    public GenerationChunkSnapshot snapshot(int cx, int cz) {
        long key = ChunkPos.toLong(cx, cz);
        GenerationChunkSnapshot cached = cachedSnapshot(key);
        if (cached != null) return cached;
        return stages.get(GenerationStageWork.Stage.CARVERS, key, () -> scoped(() -> {
            GenerationChunkSnapshot existing = cachedSnapshot(key);
            if (existing != null) return existing;
            var retained = store == null ? null : store.read(ChunkStatus.CARVERS, cx, cz);
            if (retained != null) {
                if (demand == null) raw.put(key, retained);
                else demand.retainBacked(raw, key, retained, GenerationDemandPins.CARVERS_REACH);
                return retained;
            }
            var handoff = new BiomeHandoff();
            Biomes completedBiomes = biomes(cx, cz, handoff);
            ProtoChunk chunk = handoff.take();
            if (chunk == null) chunk = completedBiomes.instantiate();
            RawRegion region = region(chunk, ChunkStatus.NOISE, 0, true);
            var access = world.getStructureAccessor().forRegion(region);
            var noise = generator.noise(context);
            var sourceChunk = chunk;
            var offer = nativeBaseNoise ? nativeNoiseOffers.get(key) : null;
            var density = offer == null ? null : offer.takeReadyOrCancel();
            try {
                NativeNoiseHeightmaps.withPrivateSource(context, sourceChunk, demand != null, () ->
                        RawOffsetSamples.withNativeDensity(context, sourceChunk, density, () ->
                                generator.populateNoise(Runnable::run, Blender.getNoBlending(), noise, access, sourceChunk).join()));
            } finally {
                if (density != null) offer.finishNoise();
            }
            chunk.setStatus(ChunkStatus.NOISE);
            generator.buildSurface(region, access, noise, chunk);
            chunk.setStatus(ChunkStatus.SURFACE);
            Blender.createCarvingMasks(region, chunk);
            generator.carve(region, world.getSeed(), noise, region.getBiomeAccess(), access, chunk, GenerationStep.Carver.AIR);
            chunk.setStatus(ChunkStatus.CARVERS);
            // The raw builder came from a single-use native BIOMES handoff or a fresh private
            // instantiation. The existing demand proof excludes opaque native-stage callbacks.
            var transferred = demand == null ? null : GenerationChunkSnapshot.transferOwnedCarvers(chunk, biomes, structures);
            var result = transferred == null ? GenerationChunkSnapshot.capture(chunk, biomes, structures) : transferred;
            if (demand == null) {
                if (store != null) store.write(ChunkStatus.CARVERS, result);
                raw.put(key, result);
            } else demand.publish(raw, key, result, GenerationDemandPins.CARVERS_REACH,
                    snapshot -> store.write(ChunkStatus.CARVERS, snapshot));
            return result;
        }));
    }

    /** In-memory view used by feature predicates. This never starts or waits for a generation stage. */
    GenerationChunkSnapshot cachedSnapshot(long key) {
        return cachedInput(raw, key, retainedCenters);
    }

    /** Reuse an already completed owner's pristine center; this reader must never start or await FEATURES. */
    static GenerationChunkSnapshot cachedInput(GenerationPayloadCache<Long, GenerationChunkSnapshot> raw, long key,
                                                LongFunction<GenerationChunkSnapshot> retainedCenters) {
        // get() releases the raw-cache monitor before the independently bounded recipe cache is queried.
        var present = raw.get(key);
        if (present != null) return present;
        var retained = retainedCenters.apply(key);
        if (retained != null && retained.pos().toLong() != key)
            throw new IllegalArgumentException("Retained CARVERS center belongs to another column");
        return retained;
    }

    private Starts starts(int cx, int cz) {
        long key = ChunkPos.toLong(cx, cz);
        Starts cached = starts.get(key);
        if (cached != null) return cached;
        return stages.get(GenerationStageWork.Stage.STARTS, key, () -> buildStarts(cx, cz, key));
    }

    private Starts buildStarts(int cx, int cz, long key) {
        Starts cached = starts.get(key);
        if (cached != null) return cached;
        GenerationChunkSnapshot knownRaw = raw.get(key);
        ProtoChunk chunk;
        if (knownRaw != null) chunk = knownRaw.instantiate();
        else {
            chunk = new ProtoChunk(new ChunkPos(cx, cz), UpgradeData.NO_UPGRADE_DATA, height, biomes, null);
            RawRegion region = new RawRegion(List.of(chunk), ChunkStatus.STRUCTURE_STARTS, -1);
            if (generateStructures) generator.setStructureStarts(world.getRegistryManager(),
                    world.getChunkManager().getStructurePlacementCalculator(), world.getStructureAccessor().forRegion(region),
                    chunk, world.getStructureTemplateManager());
            chunk.setStatus(ChunkStatus.STRUCTURE_STARTS);
        }
        cached = new Starts(chunk, biomes, structures);
        starts.put(key, cached);
        return cached;
    }

    private Biomes biomes(int cx, int cz) {
        return biomes(cx, cz, null);
    }

    private Biomes biomes(int cx, int cz, BiomeHandoff handoff) {
        long key = ChunkPos.toLong(cx, cz);
        return completedBiomes(biomeData, stages, store, demand, key, () -> buildBiomes(cx, cz, key, handoff));
    }

    /** No mutable recipient is an input to the completed BIOMES cache. */
    static Biomes completedBiomes(GenerationPayloadCache<Long, Biomes> cache, GenerationStageWork stages,
                                 DerivedGenerationStore store, long key, Supplier<Biomes> build) {
        return completedBiomes(cache, stages, store, null, key, build);
    }

    private static Biomes completedBiomes(GenerationPayloadCache<Long, Biomes> cache, GenerationStageWork stages,
                                 DerivedGenerationStore store, GenerationDemandPins demand, long key, Supplier<Biomes> build) {
        Biomes cached = cache.get(key);
        if (cached != null) return cached;
        return stages.get(GenerationStageWork.Stage.BIOMES, key, () -> {
            Biomes existing = cache.get(key);
            if (existing != null) return existing;
            if (store != null) existing = store.readBiomes(ChunkPos.getPackedX(key), ChunkPos.getPackedZ(key));
            if (existing != null) {
                if (demand == null) cache.put(key, existing);
                else demand.retainBacked(cache, key, existing, GenerationDemandPins.BIOME_REACH);
                return existing;
            }
            var generated = build.get();
            if (generated.headers.pos.toLong() != key) throw new IllegalArgumentException("Biome stage belongs to another column");
            if (demand == null) {
                if (store != null) store.writeBiomes(generated);
                cache.put(key, generated);
            } else demand.publish(cache, key, generated, GenerationDemandPins.BIOME_REACH, store::writeBiomes);
            return generated;
        });
    }

    private Biomes buildBiomes(int cx, int cz, long key, BiomeHandoff handoff) {
        GenerationChunkSnapshot knownRaw = cachedInput(raw, key, retainedCenters);
        ProtoChunk chunk = biomeInput(knownRaw, () -> {
            ProtoChunk fresh = starts(cx, cz).instantiate();
            // ChunkGenerator.addStructureReferences reads only STARTS bounds in this private region.
            // DebugInfoSender.sendStructureStart is empty on the pinned native version.
            for (int x = cx - 8; x <= cx + 8; x++) for (int z = cz - 8; z <= cz + 8; z++)
                starts(x, z).addReferencesTo(fresh);
            fresh.setStatus(ChunkStatus.STRUCTURE_REFERENCES);
            RawRegion region = region(fresh, ChunkStatus.STRUCTURE_REFERENCES, -1, false);
            var access = world.getStructureAccessor().forRegion(region);
            var noise = generator.noise(context);
            Supplier<Chunk> populate = () -> generator.populateBiomes(Runnable::run, noise, Blender.getNoBlending(), access, fresh).join();
            if (handoff == null) GenerationBiomeSampler.immutableBiomes(context, fresh, noise, populate);
            else populate.get();
            fresh.setStatus(ChunkStatus.BIOMES);
            return fresh;
        });
        var completed = new Biomes(chunk, biomes, structures);
        // Only the inline CARVERS owner may retain its just-built native sampler. The published BIOMES
        // view is already independent; cache hits and another worker's stage always instantiate it privately.
        if (handoff != null && knownRaw == null) handoff.offer(chunk);
        return completed;
    }

    /** A retained higher stage can satisfy BIOMES, but a missing value never promotes generation. */
    static ProtoChunk biomeInput(GenerationChunkSnapshot completedCarvers, Supplier<ProtoChunk> nativeBiomes) {
        return completedCarvers == null ? nativeBiomes.get() : completedCarvers.biomesView();
    }

    private RawRegion region(ProtoChunk center, ChunkStatus status, int placementRadius, boolean withBiomes) {
        return new RawRegion(new RawColumns(center, withBiomes), status, placementRadius);
    }

    /** NoiseChunkGenerator.carve:231 uses this one chunk lookup solely for its settings memo. */
    public static Chunk carverSettingsCarrier(ChunkRegion region, int cx, int cz) {
        return region instanceof RawRegion rawRegion ? rawRegion.carverSettingsCarrier(cx, cz) : null;
    }

    boolean supportsRawBiomePalettes() { return nativeRawBiomePalettes; }
    boolean supportsNativeFeatures() { return nativeFeatures; }
    GenerationDemandPins provenDemand() { return demand; }

    private final class RawColumns extends AbstractList<Chunk> {
        private static final int RADIUS = 8, WIDTH = 2 * RADIUS + 1;
        private final Chunk[] materialized = new Chunk[WIDTH * WIDTH];
        private final ProtoChunk center;
        private final boolean withBiomes;

        RawColumns(ProtoChunk center, boolean withBiomes) {
            this.center = center;
            this.withBiomes = withBiomes;
        }

        @Override public int size() { return materialized.length; }

        @Override public Chunk get(int index) {
            var ready = materialized[index];
            if (ready != null) return ready;
            ChunkPos pos = center.getPos();
            int dx = index % WIDTH - RADIUS;
            int dz = index / WIDTH - RADIUS;
            if (dx == 0 && dz == 0) ready = center;
            else if (withBiomes && Math.abs(dx) <= 1 && Math.abs(dz) <= 1)
                ready = biomes(pos.x + dx, pos.z + dz).instantiate();
            else ready = starts(pos.x + dx, pos.z + dz).instantiateHeader(headerSections);
            materialized[index] = ready;
            return ready;
        }

        Chunk carverSettingsCarrier(int cx, int cz) {
            ChunkPos pos = center.getPos();
            int dx = cx - pos.x, dz = cz - pos.z;
            int index = dx + RADIUS + (dz + RADIUS) * WIDTH;
            // A previous ordinary world read may already have prepared a more complete view.
            // Keep vanilla's use of that exact chunk and its current memo in this case.
            if (materialized[index] != null) return null;
            Biomes loaded = withBiomes && Math.abs(dx) <= 1 && Math.abs(dz) <= 1
                    ? biomeData.get(ChunkPos.toLong(cx, cz)) : null;
            Starts memo = loaded == null ? starts(cx, cz) : loaded.headers;
            return memo.carverSettingsCarrier(headerSections);
        }
    }

    /** Compact, deeply serialized STARTS state; no blocks or current live neighbor state can enter this cache. */
    static final class Starts {
        private final ChunkPos pos;
        private final HeightLimitView height;
        private final Registry<Biome> biomes;
        private final StructureContext structures;
        private final GenerationContext captured;
        private final GenerationSettings generationSettings;
        private final Map<Structure, Start> data = new HashMap<>();
        private final long retainedBytes;
        private volatile Map<Structure, BlockBox> referenceBounds;
        private record Start(ChunkPos pos, int references, NbtList children, boolean valid) { }

        Starts(ProtoChunk source, Registry<Biome> biomes, StructureContext structures) {
            if (!source.getStatus().isAtLeast(ChunkStatus.STRUCTURE_STARTS)) throw new IllegalArgumentException("Structure starts are not ready");
            this.pos = source.getPos();
            this.height = HeightLimitView.create(source.getBottomY(), source.getHeight());
            this.biomes = biomes;
            this.structures = structures;
            this.captured = GenerationContext.current();
            // NoiseChunkGenerator.carve:232 memoizes this immutable registry value on each neighbor.
            // Keep that native memo across private header clones, using the captured column's source context.
            this.generationSettings = captured == null ? null : source.getOrCreateGenerationSettings(() -> generationSettings(captured, pos));
            source.getStructureStarts().forEach((structure, start) -> data.put(structure,
                    new Start(start.getPos(), start.getReferences(), (NbtList)new StructurePiecesList(start.getChildren()).toNbt(structures), start.hasChildren())));
            long bytes = 320L + 224L * data.size();
            for (var start : data.values()) bytes = StructureMetadata.retainedSum(bytes, StructureMetadata.retainedNbtBytes(start.children()));
            retainedBytes = bytes;
        }

        private Starts(ChunkPos pos, HeightLimitView height, Registry<Biome> biomes, StructureContext structures,
                       GenerationContext captured, Map<Structure, Start> starts) {
            this.pos = pos; this.height = height; this.biomes = biomes; this.structures = structures; this.captured = captured;
            this.generationSettings = captured.call(() -> captured.withPhysicalY(() -> generationSettings(captured, pos)));
            this.data.putAll(starts);
            long bytes = 320L + 224L * data.size();
            for (var start : data.values()) bytes = StructureMetadata.retainedSum(bytes, StructureMetadata.retainedNbtBytes(start.children()));
            retainedBytes = bytes;
        }

        private static GenerationSettings generationSettings(GenerationContext captured, ChunkPos pos) {
            var generator = captured.generator();
            return generator.getGenerationSettings(generator.getBiomeSource().getBiome(
                    BiomeCoords.fromBlock(pos.getStartX()), -captured.yOffset() / 4,
                    BiomeCoords.fromBlock(pos.getStartZ()), generator.noise(captured).getMultiNoiseSampler()));
        }

        long retainedBytes() { return retainedBytes; }

        void addReferencesTo(ProtoChunk target) {
            if (data.isEmpty()) return;
            int x = target.getPos().getStartX(), z = target.getPos().getStartZ();
            var bounds = referenceBounds;
            if (bounds == null) bounds = captureReferenceBounds();
            for (var entry : bounds.entrySet()) {
                if (entry.getValue().intersectsXZ(x, z, x + 15, z + 15))
                    target.addStructureReference(entry.getKey(), pos.toLong());
            }
        }

        private synchronized Map<Structure, BlockBox> captureReferenceBounds() {
            if (referenceBounds != null) return referenceBounds;
            var bounds = new HashMap<Structure, BlockBox>();
            data.forEach((structure, start) -> {
                if (start.valid()) bounds.put(structure, instantiateStart(structure, start).getBoundingBox());
            });
            return referenceBounds = Map.copyOf(bounds);
        }

        ProtoChunk instantiate() {
            ProtoChunk result = new ProtoChunk(pos, UpgradeData.NO_UPGRADE_DATA, height, biomes, null);
            copyInto(result);
            result.setStatus(ChunkStatus.STRUCTURE_STARTS);
            return result;
        }

        /** Metadata remains privately cloned; immutable empty geometry is confined to read-only region neighbors. */
        ProtoChunk instantiateHeader(GenerationHeaderSections sections) {
            ProtoChunk result = sections.instantiate(pos, height, biomes);
            copyInto(result);
            result.setStatus(ChunkStatus.STRUCTURE_STARTS);
            return result;
        }

        /** A one-use receiver for the native settings read. It never enters the region's chunk list. */
        ProtoChunk carverSettingsCarrier(GenerationHeaderSections sections) {
            if (generationSettings == null) return null;
            ProtoChunk result = sections.instantiate(pos, height, biomes);
            result.getOrCreateGenerationSettings(() -> generationSettings);
            result.setStatus(ChunkStatus.STRUCTURE_STARTS);
            return result;
        }

        private void copyInto(ProtoChunk result) {
            if (generationSettings != null) result.getOrCreateGenerationSettings(() -> generationSettings);
            data.forEach((structure, start) -> result.setStructureStart(structure, instantiateStart(structure, start)));
        }

        private StructureStart instantiateStart(Structure structure, Start start) {
            if (!start.valid()) return StructureStart.DEFAULT;
            var pieces = GenerationStructureClone.pieces(structure, start.pos(), start.children(), structures, captured);
            return new StructureStart(structure, start.pos(), start.references(), pieces);
        }
    }

    static final class Biomes {
        private static final int FORMAT = 1;
        final Starts headers;
        final BiomeSnapshot data;
        final Map<Structure, long[]> references = new HashMap<>();
        final long retainedBytes;

        Biomes(ProtoChunk source, Registry<Biome> biomes, StructureContext structures) {
            if (source.isLightOn() || source.getBlendingData() != null || source.hasBelowZeroRetrogen())
                throw new IllegalArgumentException("Derived BIOMES require a fresh, unlit source");
            headers = new Starts(source, biomes, structures);
            data = new BiomeSnapshot(source);
            source.getStructureReferences().forEach((structure, refs) -> references.put(structure, refs.toLongArray()));
            long bytes = StructureMetadata.retainedSum(128L + 96L * references.size(), headers.retainedBytes());
            bytes = StructureMetadata.retainedSum(bytes, data.retainedBytes());
            for (long[] refs : references.values()) bytes = StructureMetadata.retainedSum(bytes, 24L + 8L * refs.length);
            retainedBytes = bytes;
        }

        long retainedBytes() { return retainedBytes; }

        ProtoChunk instantiate() {
            ProtoChunk result = new ProtoChunk(headers.pos, UpgradeData.NO_UPGRADE_DATA, data.emptySections(),
                    new net.minecraft.world.tick.SimpleTickScheduler<>(), new net.minecraft.world.tick.SimpleTickScheduler<>(), headers.height, headers.biomes, null);
            headers.copyInto(result);
            Map<Structure, it.unimi.dsi.fastutil.longs.LongSet> copied = new HashMap<>();
            references.forEach((structure, refs) -> copied.put(structure, new LongOpenHashSet(refs)));
            result.setStructureReferences(copied);
            result.setStatus(ChunkStatus.BIOMES);
            return result;
        }

        GenerationContext sourceContext() { return headers.captured; }
        ChunkPos pos() { return headers.pos; }

        /** Compact immutable BIOMES only: no blocks, native sampler, ticks or live header objects. */
        NbtCompound stageNbt(UUID scope) {
            var context = sourceContext(); requireSource(context);
            var band = context.generator().generationBand();
            if (headers.height.getBottomY() != band.getBottomY() || headers.height.getHeight() != band.getHeight())
                throw new IllegalArgumentException("Derived BIOMES differ from their native generation band");
            var nbt = new NbtCompound(); nbt.putInt("format", FORMAT); nbt.putUuid("scope", scope);
            nbt.putInt("generator_version", LogicalChunkGenerator.WORLDGEN_VERSION); nbt.putLong("seed", context.worldSeed());
            nbt.putString("dimension", context.generator().logicalDimension().toString());
            nbt.putString("profile", context.generator().verticalProfile().name()); nbt.putString("status", ChunkStatus.BIOMES.toString());
            nbt.putInt("x", headers.pos.x); nbt.putInt("z", headers.pos.z); nbt.putInt("bottom", data.bottom); nbt.putInt("height", data.height);
            var palettes = new NbtList(); var codec = codec(headers.biomes);
            for (var section : data.sections)
                palettes.add(codec.encodeStart(NbtOps.INSTANCE, BiomeSnapshot.copy(section)).getOrThrow(false, message -> { }));
            nbt.put("sections", palettes);
            Registry<Structure> registry = headers.data.isEmpty() && references.isEmpty() ? null : headers.structures.registryManager().get(RegistryKeys.STRUCTURE);
            var starts = new NbtCompound();
            headers.data.forEach((structure, start) -> {
                var value = new NbtCompound(); value.putInt("x", start.pos().x); value.putInt("z", start.pos().z);
                value.putInt("references", start.references()); value.putBoolean("valid", start.valid()); value.put("children", start.children().copy());
                starts.put(structureId(registry, structure), value);
            });
            nbt.put("starts", starts); var refs = new NbtCompound();
            references.forEach((structure, values) -> refs.putLongArray(structureId(registry, structure), values.clone()));
            nbt.put("references", refs);
            return nbt;
        }

        static Biomes fromStageNbt(NbtCompound nbt, UUID scope, ChunkPos expected, GenerationContext context,
                                  Registry<Biome> biomes, StructureContext structures) {
            return new Biomes(nbt, scope, expected, context, biomes, structures);
        }

        private Biomes(NbtCompound nbt, UUID scope, ChunkPos expected, GenerationContext context,
                       Registry<Biome> biomes, StructureContext structures) {
            requireSource(context); var band = context.generator().generationBand();
            for (String field : new String[]{"format", "generator_version", "x", "z", "bottom", "height"}) require(nbt, field, NbtElement.INT_TYPE);
            for (String field : new String[]{"dimension", "profile", "status"}) require(nbt, field, NbtElement.STRING_TYPE);
            require(nbt, "scope", NbtElement.INT_ARRAY_TYPE); require(nbt, "seed", NbtElement.LONG_TYPE);
            if (nbt.getInt("format") != FORMAT || !scope.equals(nbt.getUuid("scope"))
                    || nbt.getInt("generator_version") != LogicalChunkGenerator.WORLDGEN_VERSION || nbt.getLong("seed") != context.worldSeed()
                    || !nbt.getString("dimension").equals(context.generator().logicalDimension().toString())
                    || !nbt.getString("profile").equals(context.generator().verticalProfile().name())
                    || !nbt.getString("status").equals(ChunkStatus.BIOMES.toString()) || nbt.getInt("x") != expected.x || nbt.getInt("z") != expected.z
                    || nbt.getInt("bottom") != band.getBottomY() || nbt.getInt("height") != band.getHeight())
                throw new IllegalArgumentException("Derived BIOMES belong to another scope, input or stage");
            var encoded = compounds(nbt, "sections");
            if (encoded.size() != band.countVerticalSections()) throw new IllegalArgumentException("Derived biome section count differs from its native band");
            var palettes = new ArrayList<ReadableContainer<RegistryEntry<Biome>>>(encoded.size()); var codec = codec(biomes);
            // Native palette decoding checks storage length but not every small-palette index.
            // Resolve all 64 values before this immutable stage can enter its cache/future.
            for (var section : encoded) palettes.add(BiomeSnapshot.copy(codec.parse(NbtOps.INSTANCE, section).getOrThrow(false, message -> { })));
            data = new BiomeSnapshot(expected, band.getBottomY(), band.getHeight(), palettes);
            require(nbt, "starts", NbtElement.COMPOUND_TYPE); require(nbt, "references", NbtElement.COMPOUND_TYPE);
            var starts = nbt.getCompound("starts"); var refs = nbt.getCompound("references");
            Registry<Structure> registry = starts.isEmpty() && refs.isEmpty() ? null : structures.registryManager().get(RegistryKeys.STRUCTURE);
            Map<Structure, Starts.Start> capturedStarts = new HashMap<>();
            for (String id : starts.getKeys()) {
                require(starts, id, NbtElement.COMPOUND_TYPE); var value = starts.getCompound(id);
                for (String field : new String[]{"x", "z", "references"}) require(value, field, NbtElement.INT_TYPE);
                require(value, "valid", NbtElement.BYTE_TYPE);
                var position = new ChunkPos(value.getInt("x"), value.getInt("z"));
                var children = compounds(value, "children"); boolean valid = value.getBoolean("valid");
                if ((value.getByte("valid") != 0 && value.getByte("valid") != 1) || valid != !children.isEmpty()
                        || value.getInt("references") < 0 || (valid && !position.equals(expected)))
                    throw new IllegalArgumentException("Inconsistent derived BIOMES structure start");
                capturedStarts.put(structure(registry, id), new Starts.Start(position, value.getInt("references"), children.copy(), valid));
            }
            headers = new Starts(expected, band, biomes, structures, context, capturedStarts);
            for (String id : refs.getKeys()) { require(refs, id, NbtElement.LONG_ARRAY_TYPE); references.put(structure(registry, id), refs.getLongArray(id).clone()); }
            long bytes = StructureMetadata.retainedSum(128L + 96L * references.size(), headers.retainedBytes());
            bytes = StructureMetadata.retainedSum(bytes, data.retainedBytes());
            for (long[] values : references.values()) bytes = StructureMetadata.retainedSum(bytes, 24L + 8L * values.length);
            retainedBytes = bytes;
        }

        private static Codec<ReadableContainer<RegistryEntry<Biome>>> codec(Registry<Biome> biomes) {
            return PalettedContainer.createReadableContainerCodec(biomes.getIndexedEntries(), biomes.createEntryCodec(), PalettedContainer.PaletteProvider.BIOME, biomes.entryOf(BiomeKeys.PLAINS));
        }

        private static String structureId(Registry<Structure> registry, Structure structure) {
            var id = registry.getId(structure); if (id == null) throw new IllegalArgumentException("Unregistered derived biome structure"); return id.toString();
        }

        private static Structure structure(Registry<Structure> registry, String id) {
            return registry.getOrEmpty(new Identifier(id)).orElseThrow(() -> new IllegalArgumentException("Unknown derived biome structure " + id));
        }

        private static void requireSource(GenerationContext context) {
            if (context == null || context.frame().originYBlocks().signum() != 0 || context.samplingIdentity() != context.generator().samplingIdentity())
                throw new IllegalArgumentException("Derived BIOMES require their current native-Y source context");
        }

        private static void require(NbtCompound nbt, String field, int type) {
            if (!nbt.contains(field, type)) throw new IllegalArgumentException("Missing or invalid derived BIOMES field " + field);
        }

        private static NbtList compounds(NbtCompound nbt, String field) {
            require(nbt, field, NbtElement.LIST_TYPE); var list = (NbtList)nbt.get(field);
            if (!list.isEmpty() && list.getHeldType() != NbtElement.COMPOUND_TYPE) throw new IllegalArgumentException("Invalid derived BIOMES list " + field);
            return list;
        }
    }

    /** Single-use, same-worker transfer; never retained by a cache or a completed stage result. */
    static final class BiomeHandoff {
        private final Thread owner = Thread.currentThread();
        private ProtoChunk chunk;
        private boolean offered, taken;

        void offer(ProtoChunk chunk) {
            requireOwner();
            Objects.requireNonNull(chunk);
            if (offered || taken) throw new IllegalStateException("Biome handoff is single-use");
            if (chunk.getStatus() != ChunkStatus.BIOMES) throw new IllegalArgumentException("Biome handoff requires completed BIOMES");
            this.chunk = chunk;
            offered = true;
        }

        ProtoChunk take() {
            requireOwner();
            ProtoChunk result = chunk;
            chunk = null;
            taken = true;
            return result;
        }

        private void requireOwner() {
            if (Thread.currentThread() != owner) throw new IllegalStateException("Biome handoff belongs to another worker");
        }
    }

    /** Immutable biome palettes only: no terrain, native sampler or live chunk is retained. */
    static final class BiomeSnapshot {
        private final ChunkPos pos;
        private final int bottom, height;
        private final List<ReadableContainer<RegistryEntry<Biome>>> sections;
        private final long retainedBytes;

        BiomeSnapshot(ProtoChunk source) {
            if (source.getStatus() != ChunkStatus.BIOMES) throw new IllegalArgumentException("Biome palettes require the completed BIOMES stage");
            pos = source.getPos(); bottom = source.getBottomY(); height = source.getHeight();
            var captured = new ArrayList<ReadableContainer<RegistryEntry<Biome>>>(source.getSectionArray().length);
            long bytes = 128L + 8L * source.getSectionArray().length;
            for (var section : source.getSectionArray()) {
                var palette = copy(section.getBiomeContainer());
                captured.add(palette);
                // Native packet size reads packed storage length and palette metadata, never 64 biome voxels.
                // Match the conservative palette/object multiplier used by GenerationChunkSnapshot.
                bytes = StructureMetadata.retainedSum(bytes, 512L + 4L * palette.getPacketSize());
            }
            sections = List.copyOf(captured);
            retainedBytes = bytes;
        }

        private BiomeSnapshot(ChunkPos pos, int bottom, int height, List<ReadableContainer<RegistryEntry<Biome>>> palettes) {
            this.pos = pos; this.bottom = bottom; this.height = height; this.sections = List.copyOf(palettes);
            long bytes = 128L + 8L * palettes.size();
            for (var palette : palettes) bytes = StructureMetadata.retainedSum(bytes, 512L + 4L * palette.getPacketSize());
            retainedBytes = bytes;
        }

        long retainedBytes() { return retainedBytes; }

        void projectTo(Chunk target, int dy, Registry<Biome> biomes) {
            if (!pos.equals(target.getPos()) || (dy & 15) != 0) throw new IllegalArgumentException("Biome projection requires the same aligned column");
            var destination = target.getSectionArray();
            for (int i = 0; i < destination.length; i++) {
                int sourceY = Math.subtractExact(target.sectionIndexToCoord(i) * 16, dy);
                var palette = sourceY >= bottom && sourceY < bottom + height
                        ? copy(sections.get((sourceY - bottom) / 16)) : voidPalette(biomes);
                destination[i] = new ChunkSection(destination[i].getBlockStateContainer(), palette);
            }
        }

        private ChunkSection[] emptySections() {
            var result = new ChunkSection[sections.size()];
            for (int i = 0; i < result.length; i++) result[i] = new ChunkSection(
                    new PalettedContainer<BlockState>(net.minecraft.block.Block.STATE_IDS, net.minecraft.block.Blocks.AIR.getDefaultState(), PalettedContainer.PaletteProvider.BLOCK_STATE),
                    copy(sections.get(i)));
            return result;
        }

        static void fillVoid(Chunk target, Registry<Biome> biomes) {
            var destination = target.getSectionArray();
            for (int i = 0; i < destination.length; i++)
                destination[i] = new ChunkSection(destination[i].getBlockStateContainer(), voidPalette(biomes));
        }

        private static ReadableContainer<RegistryEntry<Biome>> voidPalette(Registry<Biome> biomes) {
            return new PalettedContainer<RegistryEntry<Biome>>(biomes.getIndexedEntries(), biomes.entryOf(BiomeKeys.THE_VOID), PalettedContainer.PaletteProvider.BIOME);
        }

        private static ReadableContainer<RegistryEntry<Biome>> copy(ReadableContainer<RegistryEntry<Biome>> source) {
            var result = source.slice();
            for (int x = 0; x < 4; x++) for (int y = 0; y < 4; y++) for (int z = 0; z < 4; z++)
                result.swapUnsafe(x, y, z, source.get(x, y, z));
            return result;
        }
    }

    /** Fresh-world regions must not query live blending data, cached neighbors, POI notifications, or lighting. */
    private final class RawRegion extends ChunkRegion {
        private final RawColumns columns;

        RawRegion(List<Chunk> chunks, ChunkStatus status, int placementRadius) {
            super(GenerationRawSource.this.world, chunks, status, placementRadius);
            columns = chunks instanceof RawColumns rawColumns ? rawColumns : null;
        }

        Chunk carverSettingsCarrier(int cx, int cz) {
            if (!nativeRawBiomePalettes || columns == null || !columns.withBiomes
                    || columns.center.getStatus() != ChunkStatus.SURFACE || GenerationContext.current() != context
                    || !isChunkLoaded(cx, cz)) return null;
            return columns.carverSettingsCarrier(cx, cz);
        }

        @Override public int getBottomY() { return height.getBottomY(); }
        @Override public int getHeight() { return height.getHeight(); }
        @Override public boolean needsBlending(ChunkPos pos, int radius) { return false; }

        @Override public RegistryEntry<Biome> getGeneratorStoredBiome(int x, int y, int z) {
            return generator.getBiomeSource().getBiome(x, y, z, generator.noise(context).getMultiNoiseSampler());
        }

        @Override public boolean setBlockState(BlockPos pos, BlockState state, int flags, int maxUpdateDepth) {
            if (!isValidForSetBlock(pos)) return false;
            Chunk chunk = getChunk(pos);
            BlockState previous = chunk.setBlockState(pos, state, false);
            // ChunkRegion.java:270-301, with world.onBlockChanged intentionally omitted: these are private prototypes.
            if (state.hasBlockEntity()) {
                NbtCompound nbt = new NbtCompound();
                nbt.putInt("x", pos.getX()); nbt.putInt("y", pos.getY()); nbt.putInt("z", pos.getZ()); nbt.putString("id", "DUMMY");
                chunk.addPendingBlockEntityNbt(nbt);
            } else if (previous != null && previous.hasBlockEntity()) chunk.removeBlockEntity(pos);
            if (state.shouldPostProcess(this, pos)) chunk.markBlockForPostProcessing(pos);
            return true;
        }

        @Override public boolean breakBlock(BlockPos pos, boolean drop, Entity entity, int maxUpdateDepth) {
            throw new IllegalStateException("Raw generation cannot publish block drops into the live world");
        }
    }

}
