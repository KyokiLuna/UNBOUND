package dev.kyoki.unbound.pager.mc;

import dev.kyoki.unbound.Unbound;
import dev.kyoki.unbound.frame.FrameRegistry;
import dev.kyoki.unbound.frame.LiveFrame;
import dev.kyoki.unbound.frame.StorageTranslation;
import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.gameplay.PagedValueStore;
import dev.kyoki.unbound.pager.Pager;
import dev.kyoki.unbound.pager.SectionStore;
import dev.kyoki.unbound.pager.PagerConfig;
import dev.kyoki.unbound.pager.RegionColdStore;
import dev.kyoki.unbound.spatial.CoordinateIdentity;
import dev.kyoki.unbound.spatial.LogicalChunkKey;
import dev.kyoki.unbound.spatial.SimulationOrigin;
import dev.kyoki.unbound.spatial.SpaceId;
import dev.kyoki.unbound.spatial.PhysicalChunkPosition;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;
import java.util.List;
import java.util.Map;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.scanner.NbtScanner;
import net.minecraft.util.math.ChunkPos;

/**
 * Chunk-NBT storage for one UNBOUND dimension directory (region / entities / poi), backed by the pager.
 * This is what replaces vanilla's {@code r.X.Z.mca} files for namespace {@code unbound} dimensions.
 * Vanilla still addresses chunks by physical {@link ChunkPos}; the key stored is the exact logical chunk, derived
 * through the current frame (ZERO until Phase 3, so logical == physical for now).
 */
public final class UnboundStorage implements AutoCloseable {
    /** Bumped when worldgen output changes; stamped on every stored chunk (Pager worldgen-version policy). */
    public static final int WORLDGEN_VERSION = dev.kyoki.unbound.worldgen.LogicalChunkGenerator.WORLDGEN_VERSION;

    /** Cheap serializer predicate; the marker is read once by storage opening or explicit fresh-world setup. */
    public static boolean canonicalSections(Path dimensionDirectory) { return SectionStorageFormat.enabled(dimensionDirectory); }

    public static void enableCanonicalSections(Path dimensionDirectory, int bottomY, int height) throws IOException {
        SectionStorageFormat.enable(dimensionDirectory, bottomY, height, CoordinateIdentityStorage.open(dimensionDirectory));
    }

    private final SpaceId space;
    private final Pager pager;
    private final Path root;
    private final LiveFrame frame;
    private final StorageTranslation.Kind kind;
    private final CanonicalWindowStorage sections;

    /** A complete native snapshot, or an explicit list of still-unknown bounded physical slots. */
    public record WindowRead(NbtCompound nbt, List<Integer> missingSections, Map<Integer, NbtCompound> pageMetadata,
            boolean anyStored, boolean needsLighting, boolean needsPageCatchUp, boolean needsPendingPreparation) {
        public WindowRead { missingSections = List.copyOf(missingSections); pageMetadata = Map.copyOf(pageMetadata); }
        public boolean ready() { return nbt != null && missingSections.isEmpty() && !needsLighting && !needsPageCatchUp && !needsPendingPreparation; }
    }

    /** Native admission must inspect/prepare before loadChunk, whose generic IO recovery can regenerate absent data. */
    public static final class IncompleteWindowException extends IOException {
        private static final long serialVersionUID = 1L;
        private final WindowRead readiness;
        IncompleteWindowException(WindowRead readiness) { super("Canonical window is not ready: " + readiness.missingSections()); this.readiness = readiness; }
        public WindowRead readiness() { return readiness; }
    }

    private UnboundStorage(SpaceId space, Path root, Pager pager, LiveFrame frame, StorageTranslation.Kind kind, CanonicalWindowStorage sections) {
        this.space = space; this.root = root; this.pager = pager; this.frame = frame; this.kind = kind; this.sections = sections;
    }

    /** Opens the pager store for a vanilla storage directory, or returns empty if it is not an UNBOUND dimension. */
    public static Optional<UnboundStorage> forDirectory(Path vanillaDirectory, boolean dsync) throws IOException {
        var space = UnboundDimensions.spaceOf(vanillaDirectory);
        if (space.isEmpty()) return Optional.empty();
        Path directory = vanillaDirectory.getParent();
        var identity = CoordinateIdentityStorage.open(directory);
        var sectionWindow = SectionStorageFormat.open(directory, identity);
        Path root = directory.resolve(sectionWindow.isPresent() ? SectionStorageFormat.DIRECTORY : "unbound-pager").resolve(vanillaDirectory.getFileName().toString());
        var config = new PagerConfig(32L << 20, 64, dsync ? PagerConfig.Durability.SYNC : PagerConfig.Durability.BATCH, WORLDGEN_VERSION, identity);
        var kind = StorageTranslation.Kind.ofDirectory(vanillaDirectory.getFileName().toString());
        // Opening the frame runs crash recovery for this dimension before any chunk is read.
        var frame = FrameRegistry.forDimension(directory, space.get());
        if (identity == CoordinateIdentity.LEGACY && frame.state().usesCompactDecimal()) {
            throw new IOException("Compact frame metadata requires the compact coordinate identity: " + directory);
        }
        var pager = new Pager(new RegionColdStore(root, config), config);
        CanonicalWindowStorage sections = null;
        if (sectionWindow.isPresent()) {
            var coordinates = new PagedValueStore(root.resolve("coordinates"));
            sections = new CanonicalWindowStorage(new SectionStore(pager, coordinates, identity), coordinates, sectionWindow.orElseThrow(), kind);
        }
        var storage = new UnboundStorage(space.get(), root, pager, frame, kind, sections);
        Unbound.LOGGER.info("UNBOUND pager storage for {} at {}", space.get(), root);
        return Optional.of(storage);
    }

    public Path root() { return root; }
    public boolean canonicalSections() { return sections != null; }
    public FrameState captureFrame() { return frame.state(); }

    FrameState sourceFrame(FrameState captured, NbtCompound nbt) throws IOException {
        if (sections != null && nbt != null && nbt.contains(CanonicalTickMetadata.STORAGE_FRAME, net.minecraft.nbt.NbtElement.STRING_TYPE))
            return FrameState.fromJson(nbt.getString(CanonicalTickMetadata.STORAGE_FRAME), frame.dir());
        return captured;
    }

    /** The exact logical chunk (in the current frame's storage space) that vanilla's physical chunk {@code pos} denotes. */
    LogicalChunkKey key(ChunkPos pos) {
        return frame.state().chunkKey(pos.x, pos.z);
    }

    /** Vanilla loads neighbours of edge chunks; positions outside the envelope can hold nothing, so they read as absent. */
    private static boolean inEnvelope(ChunkPos pos) {
        return pos.x >= -PhysicalChunkPosition.LIMIT && pos.x < PhysicalChunkPosition.LIMIT
                && pos.z >= -PhysicalChunkPosition.LIMIT && pos.z < PhysicalChunkPosition.LIMIT;
    }

    public NbtCompound read(ChunkPos pos) throws IOException {
        return readCaptured(frame.state(), pos);
    }

    /** The IO request captures its address before waiting for the native serial lane. */
    public NbtCompound readCaptured(FrameState captured, ChunkPos pos) throws IOException {
        requireSpace(captured);
        if (!inEnvelope(pos)) return null;
        if (sections != null) {
            WindowRead ready = inspect(captured, pos);
            if (!ready.anyStored() && ready.nbt() == null) return null;
            if (!ready.ready()) throw new IncompleteWindowException(ready);
            return ready.nbt();
        }
        var k = captured.chunkKey(pos.x, pos.z);
        var stored = pager.peek(k);
        if (stored.isEmpty()) return null;
        NbtCompound nbt = NbtPayload.decode(stored.get().payload());
        StorageTranslation.toCurrent(kind, nbt, k, pos.x, pos.z, captured.space().value());
        return nbt;
    }

    public void scan(ChunkPos pos, NbtScanner scanner) throws IOException {
        if (!inEnvelope(pos)) return;
        if (sections != null) { NbtCompound nbt = read(pos); if (nbt != null) nbt.accept(scanner); return; }
        var k = key(pos);
        var stored = pager.peek(k);
        if (stored.isEmpty()) return;
        NbtCompound nbt = NbtPayload.decode(stored.get().payload());
        if (StorageTranslation.isCurrent(nbt, k, pos.x, pos.z)) { NbtPayload.scan(stored.get().payload(), scanner); return; }
        StorageTranslation.toCurrent(kind, nbt, k, pos.x, pos.z, frame.space().value());
        nbt.accept(scanner);
    }

    public void scanCaptured(FrameState captured, ChunkPos pos, NbtScanner scanner) throws IOException {
        NbtCompound nbt = readCaptured(captured, pos);
        if (nbt != null) nbt.accept(scanner);
    }

    private final java.util.concurrent.atomic.AtomicLong droppedOutside = new java.util.concurrent.atomic.AtomicLong();

    /** Count of writes dropped because the chunk lies beyond vanilla's own +-30M world edge (no addressable blocks). */
    public long droppedOutsideEnvelope() { return droppedOutside.get(); }

    public void write(ChunkPos pos, NbtCompound nbt) throws IOException {
        writeCaptured(sourceFrame(frame.state(), nbt), pos, nbt);
    }

    /** Capture at IO enqueue, including null entity/POI writes which cannot carry an NBT source-frame stamp. */
    public void writeCaptured(FrameState captured, ChunkPos pos, NbtCompound nbt) throws IOException {
        requireSpace(captured);
        if (!inEnvelope(pos)) {
            if (droppedOutside.getAndIncrement() == 0) {
                Unbound.LOGGER.warn("UNBOUND: dropping write for chunk {} outside the +-30M vanilla envelope (first of possibly many; counted)", pos);
            }
            return;
        }
        if (sections != null) {
            sections.write(captured, pos, nbt);
            return;
        }
        var key = captured.chunkKey(pos.x, pos.z);
        if (nbt == null) { pager.erase(key); return; }
        var generator = PristineVoidChunk.generator(frame);
        if (PristineVoidChunk.canElide(kind, nbt, captured, WORLDGEN_VERSION, generator)
                || kind == StorageTranslation.Kind.REGION && PristineTerrainChunk.canElide(frame, captured, key, nbt)) {
            var previous = pager.peek(key);
            if (previous.isEmpty() || previous.get().worldgenVersion() == WORLDGEN_VERSION) {
                pager.erase(key); // A revert must remove an older edited payload, not merely skip the new write.
                return;
            }
        }
        StorageTranslation.stamp(nbt, pos.x, pos.z);
        pager.store(key, NbtPayload.encode(nbt));
    }

    /** Inspect a prepared destination without changing the live frame or admitting it to vanilla. */
    public WindowRead inspect(FrameState target, ChunkPos pos) throws IOException {
        requireCanonical(target); return sections.inspect(target, pos);
    }

    /** Merge authoritative saved bodies over a complete fresh candidate; the caller must finish requested light/catch-up work. */
    public WindowRead prepareMerge(FrameState target, ChunkPos pos, NbtCompound generated) throws IOException {
        requireCanonical(target); return sections.prepare(target, pos, generated);
    }

    /** Private bounded lighting can require an edited logical owner outside the currently visible window. */
    public Optional<NbtCompound> savedBodyGeometry(FrameState target, ChunkPos pos, int physicalSectionY) throws IOException {
        requireCanonical(target); return sections.bodyGeometry(target, pos, physicalSectionY);
    }

    Optional<NbtCompound> savedBeaconGeometry(FrameState target, ChunkPos pos, dev.kyoki.unbound.spatial.ExactInteger sectionY) throws IOException {
        requireCanonical(target);
        var column = target.origin().chunkKey(new PhysicalChunkPosition(pos.x, pos.z));
        return sections.beaconBodyGeometry(new dev.kyoki.unbound.spatial.LogicalSectionKey(target.space(), column.x(), sectionY, column.z()));
    }

    CanonicalBeacon.Page beaconStep(FrameState target, ChunkPos pos, int localX, int localZ,
            int topSection, dev.kyoki.unbound.spatial.ExactInteger maxExclusive) throws IOException {
        requireCanonical(target); return sections.beaconStep(target, pos, localX, localZ, topSection, maxExclusive);
    }

    public dev.kyoki.unbound.pager.CanonicalSkyRoofIndex.Revisions columnRevisions(FrameState target, ChunkPos pos) throws IOException {
        requireCanonical(target); return sections.revisions(target, pos);
    }

    /** Exact global native SKY interfaces; null columns have no recorded owner above their generated baseline. */
    public dev.kyoki.unbound.spatial.ExactInteger[] skyCutoffs(FrameState target, ChunkPos pos) throws IOException {
        requireCanonical(target); return sections.skyCutoffs(target, pos);
    }

    /** Stable source witnesses captured before a native/private LIGHT stage starts. */
    public NbtCompound captureSkyWitnesses(FrameState target, ChunkPos pos) throws IOException {
        requireCanonical(target); return sections.captureSkyWitnesses(target, pos);
    }

    public boolean validateSkyWitnesses(FrameState target, ChunkPos pos, NbtCompound witnesses) throws IOException {
        requireCanonical(target); return sections.validateSkyWitnesses(target, pos, witnesses);
    }

    public java.util.Optional<java.util.Map<dev.kyoki.unbound.spatial.LogicalChunkKey, dev.kyoki.unbound.pager.CanonicalSkyRoofIndex.Revisions>> validatedSkyWitnesses(
            FrameState target, ChunkPos pos, NbtCompound witnesses) throws IOException {
        requireCanonical(target); return sections.validatedSkyWitnesses(target, pos, witnesses);
    }

    /** Publish only the caller's completed native snapshot, then sync before committing the destination frame. */
    public void publishPrepared(FrameState target, ChunkPos pos, NbtCompound completed) throws IOException {
        requireCanonical(target);
        if (kind != StorageTranslation.Kind.REGION || !"minecraft:full".equals(completed.getString("Status")) || !completed.getBoolean("isLightOn"))
            throw new IOException("A prepared terrain window must be genuinely FULL and lit before publication");
        sections.writePrepared(target, pos, completed);
    }

    private void requireCanonical(FrameState target) {
        if (sections == null) throw new IllegalStateException("This dimension has not opted into canonical section storage");
        requireSpace(target);
    }

    private void requireSpace(FrameState target) {
        if (!space.equals(target.space())) throw new IllegalArgumentException("Storage frame belongs to another dimension");
    }

    public void sync() {
        if (sections == null) pager.flush();
        else try { sections.flush(); } catch (IOException failure) { throw new java.io.UncheckedIOException(failure); }
    }

    @Override public void close() throws IOException { if (sections == null) pager.close(); else sections.close(); }
}
