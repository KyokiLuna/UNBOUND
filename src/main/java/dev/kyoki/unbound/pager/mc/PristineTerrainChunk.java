package dev.kyoki.unbound.pager.mc;

import dev.kyoki.unbound.frame.FrameRegistry;
import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.frame.LiveFrame;
import dev.kyoki.unbound.frame.RebaseEngine;
import dev.kyoki.unbound.spatial.LogicalChunkKey;
import dev.kyoki.unbound.worldgen.LogicalChunkGenerator;
import it.unimi.dsi.fastutil.objects.Reference2ObjectLinkedOpenHashMap;
import java.lang.ref.WeakReference;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import net.minecraft.SharedConstants;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.world.ChunkSerializer;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.chunk.UpgradeData;
import net.minecraft.world.chunk.WorldChunk;

/**
 * A bounded, fresh-generation baseline, never a first-save heuristic. The fresh WorldChunk constructor
 * runs before publication (ThreadedAnvilChunkStorage:638-648). Only ordinary Y0 chunks with no pending
 * postprocessing, ticks, block entities, generated entities or upgrade work qualify. The baseline is
 * immutable: neighbor-dependent postprocessing can never become a new generation baseline.
 * A missed/evicted proof persists.
 */
public final class PristineTerrainChunk {
    // Owner-isolated reads/writes are required; the live regeneration test also verifies saved neighboring edits.
    private static final boolean REGENERATION_NEIGHBORS_ISOLATED = true;
    private static final Map<LiveFrame, Baselines> CACHES = new WeakHashMap<>();
    private static final Reference2ObjectLinkedOpenHashMap<NbtCompound, Candidate> APPROVALS =
            new Reference2ObjectLinkedOpenHashMap<>(128);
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
    static final class Token { }

    private static synchronized Baselines cache(LiveFrame frame) {
        return CACHES.computeIfAbsent(frame, ignored -> new Baselines(128, 16L << 20));
    }

    public static Candidate fresh(ServerWorld world, WorldChunk chunk, ProtoChunk source) {
        if (!REGENERATION_NEIGHBORS_ISOLATED) return null;
        if (!(world.getChunkManager().getChunkGenerator() instanceof LogicalChunkGenerator logical)
                || !logical.pristineRegenerationProven(source)) return null;
        LiveFrame live = FrameRegistry.existing(RebaseEngine.dimensionDir(world.getServer(), world.getRegistryKey()));
        if (live == null) return null;
        var generator = PristineVoidChunk.generator(live);
        FrameState frame = live.state();
        if (frame.yPageOffset() != 0 || UnboundStorage.canonicalSections(live.dir())) return null;
        if (generator == null || generator.version() != UnboundStorage.WORLDGEN_VERSION
                || !safeFreshSource(source, frame)) return null;
        NbtCompound nbt = snapshot(world, chunk);
        if (!knownShape(nbt)) return null;
        Baselines cache = cache(live);
        Token token = cache.capture(frame, nbt, true);
        return token == null ? null : new Candidate(new WeakReference<>(live), frame, frame.chunkKey(chunk.getPos().x, chunk.getPos().z), cache, token);
    }

    /** WorldChunk:451-472 has no local world mutation when all of these pre-access inputs are empty. */
    static boolean safeFreshSource(ProtoChunk source, FrameState frame) {
        if (frame.yPageOffset() != 0 || frame.coarseYSector().signum() != 0 || !source.getEntities().isEmpty() || !source.getBlockEntityPositions().isEmpty()
                || source.getBlockTickScheduler().getTickCount() != 0 || source.getFluidTickScheduler().getTickCount() != 0
                || source.getBlendingData() != null || source.getBelowZeroRetrogen() != null) return false;
        // Native locate can increment this persistent gameplay counter at STARTS, before the fresh FULL constructor.
        // Fresh regeneration would restore zero, so it must never become part of an elidable baseline.
        for (var start : source.getStructureStarts().values()) if (start.getReferences() != 0) return false;
        for (var section : source.getPostProcessingLists()) if (section != null && !section.isEmpty()) return false;
        // UpgradeData.isDone:186-191 ignores its neighbor tick lists. Compare the full empty payload too.
        return source.getUpgradeData().isDone()
                && source.getUpgradeData().toNbt().equals(UpgradeData.NO_UPGRADE_DATA.toNbt());
    }

    public static void serialized(ServerWorld world, WorldChunk chunk, NbtCompound nbt) {
        if (CAPTURING.get()) return;
        Candidate candidate = ((TrackedChunk) chunk).unbound$pristineBaseline();
        if (!current(candidate) || !knownShape(nbt)) return;
        var manager = ((ServerEntityAccess) world).unbound$entityManager();
        boolean empty = ((EntityState) manager).unbound$loadedEntitiesEmpty(chunk.getPos().toLong());
        if (!candidate.cache().matches(candidate.token(), candidate.frame(), nbt, empty)) return;
        approve(candidate, nbt);
    }

    static synchronized void approve(Candidate candidate, NbtCompound nbt) {
        // Keep identity lookup and FIFO membership in one entry. Consuming a
        // receipt releases its payload and cannot evict a future reuse of it.
        APPROVALS.put(nbt, candidate);
        if (APPROVALS.size() > 128) APPROVALS.removeFirst();
    }

    /** Called after native shutdown drains writes, including abandoned serializations. */
    public static synchronized void reset() {
        APPROVALS.clear();
        CACHES.clear();
    }

    /** Consumed by the actual storage write, bound to this exact serialization object, frame, key and snapshot. */
    static boolean canElide(LiveFrame live, FrameState frame, LogicalChunkKey key, NbtCompound nbt) {
        Candidate c;
        synchronized (PristineTerrainChunk.class) { c = APPROVALS.remove(nbt); }
        return c != null && c.live().get() == live && c.frame() == frame && c.key().equals(key) && current(c)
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

    /** Package-visible arithmetic/state kernel permits meaningful tests without manufacturing a ServerWorld. */
    static final class Baselines {
        private final int countLimit;
        private final long byteLimit;
        private final LinkedHashMap<Token, Entry> entries = new LinkedHashMap<>(16, 0.75f, true);
        private long bytes;
        private record Entry(FrameState frame, PristineSnapshot snapshot) { }
        Baselines(int countLimit, long byteLimit) { this.countLimit = countLimit; this.byteLimit = byteLimit; }
        synchronized Token capture(FrameState frame, NbtCompound nbt, boolean generatedEntitiesEmpty) {
            if (!generatedEntitiesEmpty) return null;
            var snapshot = PristineSnapshot.capture(nbt, byteLimit);
            if (snapshot == null) return null;
            Token token = new Token(); entries.put(token, new Entry(frame, snapshot)); bytes += snapshot.bytes; trim();
            return entries.containsKey(token) ? token : null;
        }
        synchronized boolean matches(Token token, FrameState frame, NbtCompound nbt, boolean entitiesLoadedEmpty) {
            Entry entry = entries.get(token);
            if (entry == null || entry.frame != frame || !entitiesLoadedEmpty) return false;
            if (entry.snapshot.matches(nbt)) return true;
            remove(token); // Never replace an edit with a first-save baseline.
            return false;
        }
        private void remove(Token token) { Entry old = entries.remove(token); if (old != null) bytes -= old.snapshot.bytes; }
        private void trim() {
            while (!entries.isEmpty() && (entries.size() > countLimit || bytes > byteLimit)) remove(entries.keySet().iterator().next());
        }
    }
}
