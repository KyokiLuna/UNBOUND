package dev.kyoki.unbound.pager.mc;

import dev.kyoki.unbound.frame.FrameRegistry;
import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.frame.LiveFrame;
import dev.kyoki.unbound.frame.RebaseEngine;
import dev.kyoki.unbound.frame.StorageTranslation;
import dev.kyoki.unbound.pager.mc.mixin.PristineServerWorldAccessor;
import dev.kyoki.unbound.spatial.LogicalChunkKey;
import dev.kyoki.unbound.spatial.Stratum;
import dev.kyoki.unbound.worldgen.LogicalChunkGenerator;
import java.lang.ref.WeakReference;
import java.util.ArrayDeque;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import net.minecraft.SharedConstants;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.ChunkSerializer;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.chunk.WorldChunk;

/**
 * A bounded, fresh-generation baseline, never a first-save heuristic. The fresh WorldChunk constructor
 * runs before publication (ThreadedAnvilChunkStorage:638-648). Postprocessing can refresh it once only
 * when its input still matches; an edit before that point invalidates it. A missed/evicted proof persists.
 */
public final class PristineTerrainChunk {
    // Capability guard, not a user option: mutable neighbor reads/writes make vanilla feature regeneration unsafe.
    // Enable only after owner-isolated feature generation proves that persisted neighboring edits are independent.
    private static final boolean REGENERATION_NEIGHBORS_ISOLATED = false;
    private static final Map<LiveFrame, Baselines> CACHES = new WeakHashMap<>();
    private static final Map<NbtCompound, Approval> APPROVALS = new IdentityHashMap<>();
    private static final ArrayDeque<NbtCompound> APPROVAL_ORDER = new ArrayDeque<>();
    private static final ThreadLocal<Boolean> CAPTURING = ThreadLocal.withInitial(() -> false);
    private static final Set<String> ROOT = Set.of("DataVersion", "xPos", "yPos", "zPos", "LastUpdate", "InhabitedTime", "Status",
            "sections", "isLightOn", "block_entities", "entities", "block_ticks", "fluid_ticks", "PostProcessing", "Heightmaps", "structures", "CarvingMasks");
    private static final Set<String> SECTION = Set.of("Y", "block_states", "biomes", "BlockLight", "SkyLight");

    private PristineTerrainChunk() { }

    public interface TrackedChunk {
        Candidate unbound$pristineBaseline();
        void unbound$pristineBaseline(Candidate candidate);
    }

    /** Includes hidden sections, unlike ServerWorld.iterateEntities(); PENDING/FRESH storage is uncertain. */
    public interface EntityState { boolean unbound$loadedEntitiesEmpty(long chunkPos); }

    public record Candidate(WeakReference<LiveFrame> live, FrameState frame, LogicalChunkKey key, Baselines cache, Token token) { }
    private record Approval(Candidate candidate) { }
    static final class Token { }

    private static synchronized Baselines cache(LiveFrame frame) {
        return CACHES.computeIfAbsent(frame, ignored -> new Baselines(128, 16L << 20));
    }

    public static Candidate fresh(ServerWorld world, WorldChunk chunk, ProtoChunk source) {
        if (!REGENERATION_NEIGHBORS_ISOLATED) return null;
        if (!(world.getChunkManager().getChunkGenerator() instanceof LogicalChunkGenerator) || !source.getEntities().isEmpty()) return null;
        LiveFrame live = FrameRegistry.existing(RebaseEngine.dimensionDir(world.getServer(), world.getRegistryKey()));
        if (live == null) return null;
        var generator = PristineVoidChunk.generator(live);
        FrameState frame = live.state();
        if (generator == null || generator.version() != UnboundStorage.WORLDGEN_VERSION
                || Stratum.VANILLA.physicalBand(frame.ySector(), generator.bottomY(), generator.topY()).isEmpty()) return null;
        NbtCompound nbt = snapshot(world, chunk);
        if (!knownShape(nbt)) return null;
        Baselines cache = cache(live);
        Token token = cache.capture(frame, nbt, true);
        return token == null ? null : new Candidate(new WeakReference<>(live), frame, frame.chunkKey(chunk.getPos().x, chunk.getPos().z), cache, token);
    }

    public static boolean beginPostProcessing(ServerWorld world, WorldChunk chunk) {
        Candidate candidate = ((TrackedChunk) chunk).unbound$pristineBaseline();
        return current(candidate) && candidate.cache().beginPostProcessing(candidate.token(), candidate.frame(), snapshot(world, chunk));
    }

    public static void finishPostProcessing(ServerWorld world, WorldChunk chunk) {
        Candidate candidate = ((TrackedChunk) chunk).unbound$pristineBaseline();
        if (current(candidate)) candidate.cache().finishPostProcessing(candidate.token(), candidate.frame(), snapshot(world, chunk));
    }

    public static void serialized(ServerWorld world, WorldChunk chunk, NbtCompound nbt) {
        if (CAPTURING.get()) return;
        Candidate candidate = ((TrackedChunk) chunk).unbound$pristineBaseline();
        if (!current(candidate) || !knownShape(nbt)) return;
        var manager = ((PristineServerWorldAccessor) world).unbound$entityManager();
        boolean empty = ((EntityState) manager).unbound$loadedEntitiesEmpty(chunk.getPos().toLong());
        if (!candidate.cache().matches(candidate.token(), candidate.frame(), nbt, empty)) return;
        approve(candidate, nbt);
    }

    static void approve(Candidate candidate, NbtCompound nbt) {
        synchronized (PristineTerrainChunk.class) {
            if (!APPROVALS.containsKey(nbt)) APPROVAL_ORDER.addLast(nbt);
            APPROVALS.put(nbt, new Approval(candidate));
            while (APPROVAL_ORDER.size() > 128) APPROVALS.remove(APPROVAL_ORDER.removeFirst());
        }
    }

    /** Consumed by the actual storage write, bound to this exact serialization object, frame, key and snapshot. */
    static boolean canElide(LiveFrame live, FrameState frame, LogicalChunkKey key, NbtCompound nbt) {
        Approval approval;
        synchronized (PristineTerrainChunk.class) { approval = APPROVALS.remove(nbt); }
        if (approval == null) return false;
        Candidate c = approval.candidate();
        return c.live().get() == live && c.frame() == frame && c.key().equals(key) && current(c)
                && c.cache().matches(c.token(), frame, nbt, true);
    }

    private static boolean current(Candidate c) {
        if (c == null) return false;
        LiveFrame live = c.live().get();
        var generator = live == null ? null : PristineVoidChunk.generator(live);
        return live != null && live.state() == c.frame() && generator != null && generator.version() == UnboundStorage.WORLDGEN_VERSION;
    }

    private static NbtCompound snapshot(ServerWorld world, WorldChunk chunk) {
        boolean old = CAPTURING.get();
        CAPTURING.set(true);
        try { return ChunkSerializer.serialize(world, chunk); }
        finally { CAPTURING.set(old); }
    }

    private static boolean knownShape(NbtCompound nbt) {
        if (!ROOT.containsAll(nbt.getKeys()) || nbt.getInt("DataVersion") != SharedConstants.getGameVersion().getSaveVersion().getId()
                || !nbt.getString("Status").equals("minecraft:full") || !nbt.getBoolean("isLightOn")) return false;
        for (NbtElement entry : nbt.getList("sections", NbtElement.COMPOUND_TYPE)) {
            if (!(entry instanceof NbtCompound section) || !SECTION.containsAll(section.getKeys())) return false;
        }
        return true;
    }

    private static NbtCompound canonical(NbtCompound nbt) {
        NbtCompound copy = nbt.copy();
        copy.remove("LastUpdate"); // Serializer wall clock, not simulation state.
        copy.remove(StorageTranslation.STAMP); // Transport metadata, never a generation input.
        return copy;
    }

    /** Package-visible arithmetic/state kernel permits meaningful tests without manufacturing a ServerWorld. */
    static final class Baselines {
        private final int countLimit;
        private final long byteLimit;
        private final LinkedHashMap<Token, Entry> entries = new LinkedHashMap<>(16, 0.75f, true);
        private long bytes;
        private static final class Entry {
            final FrameState frame;
            NbtCompound nbt;
            boolean postAvailable = true, refreshing;
            Entry(FrameState frame, NbtCompound nbt) { this.frame = frame; this.nbt = nbt; }
        }
        Baselines(int countLimit, long byteLimit) { this.countLimit = countLimit; this.byteLimit = byteLimit; }
        synchronized Token capture(FrameState frame, NbtCompound nbt, boolean generatedEntitiesEmpty) {
            if (!generatedEntitiesEmpty) return null;
            NbtCompound copy = canonical(nbt);
            if (copy.getSizeInBytes() <= 0 || copy.getSizeInBytes() > byteLimit) return null;
            Token token = new Token(); entries.put(token, new Entry(frame, copy)); bytes += copy.getSizeInBytes(); trim();
            return entries.containsKey(token) ? token : null;
        }
        synchronized boolean matches(Token token, FrameState frame, NbtCompound nbt, boolean entitiesLoadedEmpty) {
            Entry entry = entries.get(token);
            if (entry == null || entry.refreshing || entry.frame != frame || !entitiesLoadedEmpty) return false;
            if (entry.nbt.equals(canonical(nbt))) return true;
            remove(token); // Never replace an edit with a first-save baseline.
            return false;
        }
        synchronized boolean beginPostProcessing(Token token, FrameState frame, NbtCompound nbt) {
            Entry entry = entries.get(token);
            if (entry == null || !entry.postAvailable || !matches(token, frame, nbt, true)) return false;
            entry.postAvailable = false; entry.refreshing = true;
            return true;
        }
        synchronized void finishPostProcessing(Token token, FrameState frame, NbtCompound nbt) {
            Entry entry = entries.get(token);
            if (entry == null || !entry.refreshing || entry.frame != frame) return;
            NbtCompound next = canonical(nbt);
            if (next.getSizeInBytes() <= 0 || next.getSizeInBytes() > byteLimit) { remove(token); return; }
            bytes -= entry.nbt.getSizeInBytes(); entry.nbt = next; bytes += entry.nbt.getSizeInBytes(); entry.refreshing = false; trim();
        }
        private void remove(Token token) { Entry old = entries.remove(token); if (old != null) bytes -= old.nbt.getSizeInBytes(); }
        private void trim() {
            while (!entries.isEmpty() && (entries.size() > countLimit || bytes > byteLimit)) remove(entries.keySet().iterator().next());
        }
    }
}
