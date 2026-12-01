package dev.kyoki.unbound.worldgen;

import dev.kyoki.unbound.pager.Pager;
import dev.kyoki.unbound.pager.PagerConfig;
import dev.kyoki.unbound.pager.RegionColdStore;
import dev.kyoki.unbound.spatial.LogicalChunkKey;
import dev.kyoki.unbound.spatial.PhysicalChunkPosition;
import dev.kyoki.unbound.spatial.SimulationOrigin;
import dev.kyoki.unbound.spatial.SpaceId;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.ref.Cleaner;
import java.lang.ref.Reference;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Objects;
import java.util.UUID;
import java.util.List;
import java.util.ArrayList;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.util.crash.CrashException;
import net.minecraft.registry.Registry;
import net.minecraft.structure.StructureContext;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.chunk.ChunkStatus;

/**
 * Disposable immutable source stages behind the existing decoded LRUs. A write finishes on
 * its requesting native worker before the stage future completes; no queued payload or warm
 * byte cache can grow behind generation. This store never reads or writes saved world owners.
 */
final class DerivedGenerationStore implements Closeable {
    private static final Cleaner CLEANER = Cleaner.create();
    private static final SpaceId BIOMES = new SpaceId("unbound:derived_biomes");
    private static final SpaceId CARVERS = new SpaceId("unbound:derived_carvers");
    private static final SpaceId MERGED = new SpaceId("unbound:derived_merged");
    private static final SpaceId POPULATION = new SpaceId("unbound:derived_population");
    private static final int POPULATION_FORMAT = 1;
    private final GenerationContext context;
    private final Registry<Biome> biomes;
    private final StructureContext structures;
    private final UUID scope;
    private final Pager pager;
    private final Path directory;
    // Concurrent readers/builders are allowed. Only lifetime teardown waits for operations.
    private final ReentrantReadWriteLock lifetime = new ReentrantReadWriteLock();
    private final Cleanup cleanup;
    private final Cleaner.Cleanable cleanable;

    DerivedGenerationStore(GenerationContext context, Registry<Biome> biomes, StructureContext structures) throws IOException {
        this(context, biomes, structures, open(context, biomes, structures, null));
    }

    DerivedGenerationStore(GenerationContext context, Registry<Biome> biomes, StructureContext structures,
                           Path temporaryParent) throws IOException {
        this(context, biomes, structures, open(context, biomes, structures, Objects.requireNonNull(temporaryParent)));
    }

    private record Opened(Pager pager, Path directory) { }

    private DerivedGenerationStore(GenerationContext context, Registry<Biome> biomes, StructureContext structures, Opened opened) {
        this(context, biomes, structures, UUID.randomUUID(), opened.pager(), opened.directory());
    }

    /** Package-private backing injection exercises real codec/identity checks and IO failures. */
    DerivedGenerationStore(GenerationContext context, Registry<Biome> biomes, StructureContext structures,
                           UUID scope, Pager pager, Path directory) {
        requireCurrent(context);
        this.context = context; this.biomes = Objects.requireNonNull(biomes); this.structures = Objects.requireNonNull(structures);
        this.scope = Objects.requireNonNull(scope); this.pager = Objects.requireNonNull(pager); this.directory = directory;
        cleanup = new Cleanup(pager, directory, lifetime);
        cleanable = CLEANER.register(this, cleanup);
    }

    private static Opened open(GenerationContext context, Registry<Biome> biomes, StructureContext structures, Path parent) throws IOException {
        requireCurrent(context);
        Objects.requireNonNull(biomes); Objects.requireNonNull(structures);
        Path directory;
        if (parent == null) directory = Files.createTempDirectory("unbound-generation-");
        else {
            Files.createDirectories(parent);
            directory = Files.createTempDirectory(parent, "unbound-generation-");
        }
        var config = new PagerConfig(0, PagerConfig.defaults(LogicalChunkGenerator.WORLDGEN_VERSION).openRegionLimit(),
                PagerConfig.Durability.BATCH, LogicalChunkGenerator.WORLDGEN_VERSION);
        try { return new Opened(new Pager(new RegionColdStore(directory, config), config), directory); }
        catch (IOException | RuntimeException failure) {
            try { removeDirectory(directory); } catch (IOException cleanup) { failure.addSuppressed(cleanup); }
            throw failure;
        }
    }

    /** A real miss is null; malformed payloads and failed reads propagate instead of regenerating silently. */
    GenerationChunkSnapshot read(ChunkStatus stage, int chunkX, int chunkZ) {
        lifetime.readLock().lock();
        try {
            requireOpen();
            var position = new ChunkPos(chunkX, chunkZ);
            var stored = pager.peek(key(stage, position));
            if (stored.isEmpty()) return null;
            var value = stored.orElseThrow();
            if (value.worldgenVersion() != LogicalChunkGenerator.WORLDGEN_VERSION)
                throw new IOException("Derived generation content version changed");
            GenerationChunkSnapshot snapshot;
            try (var input = new DataInputStream(new ByteArrayInputStream(value.payload()))) {
                NbtCompound nbt;
                try { nbt = NbtIo.read(input); }
                catch (CrashException malformed) { throw new IOException("Malformed derived generation NBT", malformed); }
                if (nbt == null || input.read() != -1) throw new IOException("Invalid complete derived generation payload");
                snapshot = GenerationChunkSnapshot.fromStageNbt(nbt, scope, position, stage, context, biomes, structures);
            }
            requireCurrent(context);
            return snapshot;
        } catch (IOException failure) { throw new UncheckedIOException("Could not read derived generation stage", failure); }
        finally { lifetime.readLock().unlock(); Reference.reachabilityFence(this); }
    }

    /** The caller's existing stage single-flight owns duplicate builds and publication order. */
    void write(ChunkStatus stage, GenerationChunkSnapshot snapshot) {
        lifetime.readLock().lock();
        try {
            requireOpen(); Objects.requireNonNull(snapshot);
            var key = key(stage, snapshot.pos());
            if (snapshot.status() != stage) throw new IllegalArgumentException("Derived generation stage differs from snapshot status");
            var owner = snapshot.sourceContext();
            if (owner == null || owner.generator() != context.generator() || owner.samplingIdentity() != context.samplingIdentity()
                    || !owner.frame().equals(context.frame()) || snapshot.biomeRegistry() != biomes)
                throw new IllegalArgumentException("Derived generation snapshot belongs to another captured source");
            byte[] payload;
            try (var bytes = new ByteArrayOutputStream(); var output = new DataOutputStream(bytes)) {
                NbtIo.write(snapshot.stageNbt(scope), output); output.flush(); payload = bytes.toByteArray();
            }
            requireCurrent(context);
            pager.store(key, payload);
            requireCurrent(context);
        } catch (IOException failure) { throw new UncheckedIOException("Could not write derived generation stage", failure); }
        finally { lifetime.readLock().unlock(); Reference.reachabilityFence(this); }
    }

    /** Compact palettes/headers only, behind the same bounded decoded BIOMES cache. */
    GenerationRawSource.Biomes readBiomes(int chunkX, int chunkZ) {
        lifetime.readLock().lock();
        try {
            requireOpen(); var position = new ChunkPos(chunkX, chunkZ);
            var stored = pager.peek(key(BIOMES, position));
            if (stored.isEmpty()) return null;
            var value = stored.orElseThrow();
            if (value.worldgenVersion() != LogicalChunkGenerator.WORLDGEN_VERSION) throw new IOException("Derived BIOMES content version changed");
            NbtCompound nbt;
            try (var input = new DataInputStream(new ByteArrayInputStream(value.payload()))) {
                try { nbt = NbtIo.read(input); }
                catch (CrashException malformed) { throw new IOException("Malformed derived BIOMES NBT", malformed); }
                if (nbt == null || input.read() != -1) throw new IOException("Invalid complete derived BIOMES payload");
            }
            var result = GenerationRawSource.Biomes.fromStageNbt(nbt, scope, position, context, biomes, structures);
            requireCurrent(context);
            return result;
        } catch (IOException failure) { throw new UncheckedIOException("Could not read derived BIOMES", failure); }
        finally { lifetime.readLock().unlock(); Reference.reachabilityFence(this); }
    }

    /** Finish the worker's spill before its stage future and decoded cache are published. */
    void writeBiomes(GenerationRawSource.Biomes snapshot) {
        lifetime.readLock().lock();
        try {
            requireOpen(); Objects.requireNonNull(snapshot); requirePopulationOwner(snapshot.sourceContext());
            if (snapshot.biomeRegistry() != biomes) throw new IllegalArgumentException("Derived BIOMES snapshot belongs to another registry");
            byte[] payload;
            try (var bytes = new ByteArrayOutputStream(); var output = new DataOutputStream(bytes)) {
                NbtIo.write(snapshot.stageNbt(scope), output); output.flush(); payload = bytes.toByteArray();
            }
            requirePopulationOwner(snapshot.sourceContext());
            pager.store(key(BIOMES, snapshot.pos()), payload);
            requirePopulationOwner(snapshot.sourceContext());
        } catch (IOException failure) { throw new UncheckedIOException("Could not write derived BIOMES", failure); }
        finally { lifetime.readLock().unlock(); Reference.reachabilityFence(this); }
    }

    void requirePopulationOwner(GenerationContext owner) {
        requireCurrent(context);
        if (owner == null || owner.generator() != context.generator() || owner.samplingIdentity() != context.samplingIdentity()
                || !owner.frame().equals(context.frame()))
            throw new IllegalArgumentException("Derived population belongs to another captured source");
    }

    /** A completed empty list differs from a miss; callers always own the decoded entity compounds. */
    List<NbtCompound> readPopulation(GenerationContext owner, int chunkX, int chunkZ) {
        lifetime.readLock().lock();
        try {
            requireOpen(); requirePopulationOwner(owner);
            var pos = new ChunkPos(chunkX, chunkZ);
            var stored = pager.peek(key(POPULATION, pos));
            if (stored.isEmpty()) return null;
            var value = stored.orElseThrow();
            if (value.worldgenVersion() != LogicalChunkGenerator.WORLDGEN_VERSION)
                throw new IOException("Derived population content version changed");
            NbtCompound nbt;
            try (var input = new DataInputStream(new ByteArrayInputStream(value.payload()))) {
                try { nbt = NbtIo.read(input); }
                catch (CrashException malformed) { throw new IOException("Malformed derived population NBT", malformed); }
                if (nbt == null || input.read() != -1) throw new IOException("Invalid complete derived population payload");
            }
            requirePopulationEnvelope(nbt, pos);
            var list = (NbtList) nbt.get("entities");
            if (!list.isEmpty() && list.getHeldType() != NbtElement.COMPOUND_TYPE)
                throw new IllegalArgumentException("Derived population entities are not compounds");
            var entities = new ArrayList<NbtCompound>(list.size());
            for (var entity : list) entities.add(((NbtCompound) entity).copy());
            requirePopulationOwner(owner);
            return List.copyOf(entities);
        } catch (IOException failure) { throw new UncheckedIOException("Could not read derived population", failure); }
        finally { lifetime.readLock().unlock(); Reference.reachabilityFence(this); }
    }

    /** Publish this small immutable result before its existing POPULATION stage future completes. */
    void writePopulation(GenerationContext owner, int chunkX, int chunkZ, List<NbtCompound> entities) {
        lifetime.readLock().lock();
        try {
            requireOpen(); requirePopulationOwner(owner);
            var pos = new ChunkPos(chunkX, chunkZ); var band = context.generator().generationBand();
            var nbt = new NbtCompound(); nbt.putInt("format", POPULATION_FORMAT); nbt.putUuid("scope", scope);
            nbt.putInt("generator_version", LogicalChunkGenerator.WORLDGEN_VERSION);
            nbt.putLong("seed", context.worldSeed()); nbt.putString("dimension", context.generator().logicalDimension().toString());
            nbt.putString("profile", context.generator().verticalProfile().name());
            nbt.putInt("x", pos.x); nbt.putInt("z", pos.z); nbt.putString("status", "population");
            nbt.putInt("bottom", band.getBottomY()); nbt.putInt("height", band.getHeight());
            var list = new NbtList(); for (var entity : entities) list.add(entity.copy()); nbt.put("entities", list);
            byte[] payload;
            try (var bytes = new ByteArrayOutputStream(); var output = new DataOutputStream(bytes)) {
                NbtIo.write(nbt, output); output.flush(); payload = bytes.toByteArray();
            }
            requirePopulationOwner(owner);
            pager.store(key(POPULATION, pos), payload);
            requirePopulationOwner(owner);
        } catch (IOException failure) { throw new UncheckedIOException("Could not write derived population", failure); }
        finally { lifetime.readLock().unlock(); Reference.reachabilityFence(this); }
    }

    private void requirePopulationEnvelope(NbtCompound nbt, ChunkPos expected) {
        for (var field : new String[]{"format", "generator_version", "x", "z", "bottom", "height"})
            if (!nbt.contains(field, NbtElement.INT_TYPE)) throw new IllegalArgumentException("Missing derived population integer " + field);
        for (var field : new String[]{"dimension", "profile", "status"})
            if (!nbt.contains(field, NbtElement.STRING_TYPE)) throw new IllegalArgumentException("Missing derived population string " + field);
        if (!nbt.contains("seed", NbtElement.LONG_TYPE) || !nbt.contains("scope", NbtElement.INT_ARRAY_TYPE)
                || !nbt.contains("entities", NbtElement.LIST_TYPE))
            throw new IllegalArgumentException("Missing derived population owner or entities");
        var band = context.generator().generationBand();
        if (nbt.getInt("format") != POPULATION_FORMAT || !scope.equals(nbt.getUuid("scope"))
                || nbt.getInt("generator_version") != LogicalChunkGenerator.WORLDGEN_VERSION || nbt.getLong("seed") != context.worldSeed()
                || !nbt.getString("dimension").equals(context.generator().logicalDimension().toString())
                || !nbt.getString("profile").equals(context.generator().verticalProfile().name())
                || nbt.getInt("x") != expected.x || nbt.getInt("z") != expected.z || !nbt.getString("status").equals("population")
                || nbt.getInt("bottom") != band.getBottomY() || nbt.getInt("height") != band.getHeight())
            throw new IllegalArgumentException("Derived population belongs to another scope, input or stage");
    }

    private LogicalChunkKey key(ChunkStatus stage, ChunkPos position) {
        SpaceId space;
        if (stage == ChunkStatus.CARVERS) space = CARVERS;
        else if (stage == ChunkStatus.FEATURES) space = MERGED;
        else throw new IllegalArgumentException("Only immutable CARVERS and MERGED source stages may spill");
        return key(space, position);
    }

    private LogicalChunkKey key(SpaceId space, ChunkPos position) {
        var origin = context.frame().origin();
        return new SimulationOrigin(space, origin.sectorX(), origin.sectorZ())
                .chunkKey(new PhysicalChunkPosition(position.x, position.z));
    }

    private static void requireCurrent(GenerationContext context) {
        Objects.requireNonNull(context);
        if (context.samplingIdentity() != context.generator().samplingIdentity())
            throw new IllegalArgumentException("Derived source belongs to an earlier sampling lifetime");
        if (context.frame().originYBlocks().signum() != 0)
            throw new IllegalArgumentException("Derived source requires the canonical native-Y chart");
    }

    private void requireOpen() {
        if (cleanup.closed) throw new IllegalStateException("Derived generation store is closed");
        requireCurrent(context);
    }

    Path directory() { return directory; }
    long warmBytes() { return pager.warmBytes(); }

    @Override public void close() throws IOException {
        try { cleanup.close(); }
        finally { cleanable.clean(); Reference.reachabilityFence(this); }
    }

    /** The Cleaner action must never capture a context, generator, world or its referent. */
    private static final class Cleanup implements Runnable {
        private final Pager pager;
        private final Path directory;
        private final ReentrantReadWriteLock lifetime;
        private boolean closed;

        Cleanup(Pager pager, Path directory, ReentrantReadWriteLock lifetime) {
            this.pager = pager; this.directory = directory; this.lifetime = lifetime;
        }

        void close() throws IOException {
            lifetime.writeLock().lock();
            try {
                if (closed) return;
                closed = true;
                IOException failure = null;
                try { pager.close(); } catch (IOException invalid) { failure = invalid; }
                catch (UncheckedIOException invalid) {
                    failure = invalid.getCause();
                    for (var suppressed : invalid.getSuppressed()) failure.addSuppressed(suppressed);
                }
                finally {
                    if (directory != null) try { removeDirectory(directory); }
                    catch (IOException invalid) { if (failure == null) failure = invalid; else failure.addSuppressed(invalid); }
                }
                if (failure != null) throw failure;
            } finally { lifetime.writeLock().unlock(); }
        }

        @Override public void run() {
            try { close(); }
            catch (IOException failure) {
                dev.kyoki.unbound.Unbound.LOGGER.error("Cannot clean unused disposable generation stage store", failure);
            }
        }
    }

    private static void removeDirectory(Path directory) throws IOException {
        Files.walkFileTree(directory, new SimpleFileVisitor<>() {
            @Override public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException {
                Files.delete(file); return FileVisitResult.CONTINUE;
            }
            @Override public FileVisitResult postVisitDirectory(Path path, IOException failure) throws IOException {
                if (failure != null) throw failure;
                Files.delete(path); return FileVisitResult.CONTINUE;
            }
        });
    }
}
