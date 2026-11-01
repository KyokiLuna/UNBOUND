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
import java.util.concurrent.locks.ReentrantReadWriteLock;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtCompound;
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
    private static final SpaceId CARVERS = new SpaceId("unbound:derived_carvers");
    private static final SpaceId MERGED = new SpaceId("unbound:derived_merged");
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
                    || !owner.frame().equals(context.frame()))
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

    private LogicalChunkKey key(ChunkStatus stage, ChunkPos position) {
        SpaceId space;
        if (stage == ChunkStatus.CARVERS) space = CARVERS;
        else if (stage == ChunkStatus.FEATURES) space = MERGED;
        else throw new IllegalArgumentException("Only immutable CARVERS and MERGED source stages may spill");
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
