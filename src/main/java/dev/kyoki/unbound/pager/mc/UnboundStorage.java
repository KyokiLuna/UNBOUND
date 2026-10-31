package dev.kyoki.unbound.pager.mc;

import dev.kyoki.unbound.Unbound;
import dev.kyoki.unbound.frame.FrameRegistry;
import dev.kyoki.unbound.frame.LiveFrame;
import dev.kyoki.unbound.frame.StorageTranslation;
import dev.kyoki.unbound.pager.Pager;
import dev.kyoki.unbound.pager.PagerConfig;
import dev.kyoki.unbound.pager.RegionColdStore;
import dev.kyoki.unbound.spatial.LogicalChunkKey;
import dev.kyoki.unbound.spatial.SimulationOrigin;
import dev.kyoki.unbound.spatial.SpaceId;
import dev.kyoki.unbound.spatial.PhysicalChunkPosition;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;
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

    private final SpaceId space;
    private final Pager pager;
    private final Path root;
    private final LiveFrame frame;
    private final StorageTranslation.Kind kind;

    private UnboundStorage(SpaceId space, Path root, Pager pager, LiveFrame frame, StorageTranslation.Kind kind) {
        this.space = space; this.root = root; this.pager = pager; this.frame = frame; this.kind = kind;
    }

    /** Opens the pager store for a vanilla storage directory, or returns empty if it is not an UNBOUND dimension. */
    public static Optional<UnboundStorage> forDirectory(Path vanillaDirectory, boolean dsync) throws IOException {
        var space = UnboundDimensions.spaceOf(vanillaDirectory);
        if (space.isEmpty()) return Optional.empty();
        Path root = vanillaDirectory.getParent().resolve("unbound-pager").resolve(vanillaDirectory.getFileName().toString());
        var config = new PagerConfig(32L << 20, 64, dsync ? PagerConfig.Durability.SYNC : PagerConfig.Durability.BATCH, WORLDGEN_VERSION);
        var kind = StorageTranslation.Kind.ofDirectory(vanillaDirectory.getFileName().toString());
        // Opening the frame runs crash recovery for this dimension before any chunk is read.
        var frame = FrameRegistry.forDimension(vanillaDirectory.getParent(), space.get());
        var storage = new UnboundStorage(space.get(), root, new Pager(new RegionColdStore(root, config), config), frame, kind);
        Unbound.LOGGER.info("UNBOUND pager storage for {} at {}", space.get(), root);
        return Optional.of(storage);
    }

    public Path root() { return root; }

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
        if (!inEnvelope(pos)) return null;
        var k = key(pos);
        var stored = pager.peek(k);
        if (stored.isEmpty()) return null;
        NbtCompound nbt = NbtPayload.decode(stored.get().payload());
        StorageTranslation.toCurrent(kind, nbt, k, pos.x, pos.z, frame.space().value());
        return nbt;
    }

    public void scan(ChunkPos pos, NbtScanner scanner) throws IOException {
        if (!inEnvelope(pos)) return;
        var k = key(pos);
        var stored = pager.peek(k);
        if (stored.isEmpty()) return;
        NbtCompound nbt = NbtPayload.decode(stored.get().payload());
        if (StorageTranslation.isCurrent(nbt, k, pos.x, pos.z)) { NbtPayload.scan(stored.get().payload(), scanner); return; }
        StorageTranslation.toCurrent(kind, nbt, k, pos.x, pos.z, frame.space().value());
        nbt.accept(scanner);
    }

    private final java.util.concurrent.atomic.AtomicLong droppedOutside = new java.util.concurrent.atomic.AtomicLong();

    /** Count of writes dropped because the chunk lies beyond vanilla's own +-30M world edge (no addressable blocks). */
    public long droppedOutsideEnvelope() { return droppedOutside.get(); }

    public void write(ChunkPos pos, NbtCompound nbt) throws IOException {
        if (!inEnvelope(pos)) {
            if (droppedOutside.getAndIncrement() == 0) {
                Unbound.LOGGER.warn("UNBOUND: dropping write for chunk {} outside the +-30M vanilla envelope (first of possibly many; counted)", pos);
            }
            return;
        }
        var captured = frame.state();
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

    public void sync() { pager.flush(); }

    @Override public void close() throws IOException { pager.close(); }
}
