package dev.kyoki.unbound.pager.mc;

import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.frame.RebaseEngine;
import dev.kyoki.unbound.pager.CanonicalSkyRoofIndex;
import dev.kyoki.unbound.spatial.LogicalChunkKey;
import dev.kyoki.unbound.worldgen.GenerationLightRestore;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.server.world.ServerLightingProvider;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.LightType;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.WrapperProtoChunk;
import net.minecraft.world.chunk.WorldChunk;
import net.minecraft.world.chunk.light.ChunkLightProvider;

/** A saved native LIGHT import may reuse its solve only while both durable and live owners remain exact. */
public final class CanonicalSavedLight {
    private CanonicalSavedLight() { }

    /** IO owns membership and invalidation; native workers read only the volatile admission state. */
    public static final class Lease implements AutoCloseable {
        final FrameState frame;
        final ChunkPos pos;
        final LogicalChunkKey target;
        final Map<LogicalChunkKey, CanonicalSkyRoofIndex.Revisions> sources;
        private final Consumer<Lease> release;
        private final AtomicBoolean closed = new AtomicBoolean();
        private volatile boolean valid = true, writing;
        Lease(FrameState frame, ChunkPos pos, LogicalChunkKey target,
                Map<LogicalChunkKey, CanonicalSkyRoofIndex.Revisions> sources, Consumer<Lease> release) {
            this.frame = frame; this.pos = pos; this.target = target; this.sources = Map.copyOf(sources); this.release = release;
        }
        public boolean usable(FrameState current, ChunkPos position) {
            return valid && !writing && !closed.get() && frame.equals(current) && pos.equals(position);
        }
        void beginWrite(LogicalChunkKey column) { writing = true; if (target.equals(column)) valid = false; }
        void endWrite(LogicalChunkKey column, CanonicalSkyRoofIndex.Revisions current) {
            var before = sources.get(column);
            if (current == null || !before.geometry().equals(current.geometry()) || !before.sky().equals(current.sky())) valid = false;
            writing = false;
        }
        void invalidate() { valid = false; }
        @Override public void close() { if (closed.compareAndSet(false, true)) release.accept(this); }
    }

    record State(Object owner, Object geometry, Object proof, boolean authority) { }
    @FunctionalInterface interface Source { State loaded(int x, int z); }
    static final class Fence {
        private final ChunkPos center;
        private final State[] owners;
        private Fence(ChunkPos center, State[] owners) { this.center = center; this.owners = owners; }
        static Fence capture(ChunkPos center, Object target, Source source) {
            State[] states = new State[9]; int i = 0;
            for (int z = center.z - 1; z <= center.z + 1; z++) for (int x = center.x - 1; x <= center.x + 1; x++, i++) {
                State state = source.loaded(x, z);
                if (state == null || !state.authority() || state.owner() == null || state.geometry() == null || state.proof() == null) return null;
                states[i] = state;
            }
            return states[4].owner() == target ? new Fence(center, states) : null;
        }
        boolean unchanged(Source source) {
            int i = 0;
            for (int z = center.z - 1; z <= center.z + 1; z++) for (int x = center.x - 1; x <= center.x + 1; x++, i++) {
                State current = source.loaded(x, z), before = owners[i];
                if (current == null || !current.authority() || current.owner() != before.owner()
                        || current.geometry() != before.geometry() || current.proof() != before.proof()) return false;
            }
            return true;
        }
        boolean ownsProviders(ServerLightingProvider lighting) {
            // Called only on the native light lane, after doLightUpdates cleared its two-entry chunk caches.
            for (LightType type : LightType.values()) if (lighting.get(type) instanceof ChunkLightProvider<?, ?> provider) {
                int i = 0;
                for (int z = center.z - 1; z <= center.z + 1; z++) for (int x = center.x - 1; x <= center.x + 1; x++, i++) {
                    var geometry = provider.getChunk(x, z);
                    if (!(geometry instanceof Chunk chunk) || unwrap(chunk) != owners[i].owner()) return false;
                }
            }
            return true;
        }
    }

    private static Chunk unwrap(Chunk chunk) { return chunk instanceof WrapperProtoChunk wrapper ? wrapper.getWrappedChunk() : chunk; }
    private static State live(ServerWorld world, FrameState frame, int x, int z) {
        var visible = world.getChunkManager().getChunk(x, z);
        if (!(visible instanceof Chunk chunk)) return null;
        Chunk owner = unwrap(chunk);
        var proof = CanonicalSkyLight.attached(owner);
        boolean authority = owner instanceof WorldChunk && owner.getStatus() == ChunkStatus.FULL && proof != null
                && proof.matches(frame, owner.getPos(), owner.getBottomSectionCoord(), owner.getTopSectionCoord());
        return new State(owner, ((CanonicalSkyLight.Tracked)owner).unbound$geometryToken(), proof, authority);
    }

    public static void attach(ServerWorld world, Chunk chunk, Lease lease) {
        if (lease == null) return;
        if (!(world.getChunkManager().getLightingProvider() instanceof CanonicalSkyLight.GuardTracked guards)) { lease.close(); return; }
        Chunk owner = unwrap(chunk); var tracked = (CanonicalSkyLight.Tracked)owner;
        Lease previous = tracked.unbound$savedLight();
        if (previous != null) previous.close();
        tracked.unbound$savedLight(lease);
        previous = guards.unbound$skyGuards().savedLights.put(owner.getPos().toLong(), lease);
        if (previous != null && previous != lease) previous.close();
    }

    /** Native PRE_UPDATE ordering puts imports before this check, and completion before releasing its lease. */
    public static CompletableFuture<Chunk> restore(ServerLightingProvider lighting, Chunk chunk, FrameState frame,
            Supplier<CompletableFuture<Chunk>> nativeLight) {
        Chunk owner = unwrap(chunk); var tracked = (CanonicalSkyLight.Tracked)owner;
        Lease lease = tracked.unbound$savedLight();
        if (lease == null) { GenerationLightRestore.reconcileEdges(lighting, chunk); return nativeLight.get(); }
        try {
            ServerWorld world = lighting instanceof CanonicalSkyLight.GuardTracked guards ? guards.unbound$skyWorld() : null;
            Source source = (x, z) -> world == null ? null : live(world, frame, x, z);
            Fence fence = world != null && lease.usable(frame, chunk.getPos()) ? Fence.capture(chunk.getPos(), owner, source) : null;
            if (fence == null) {
                GenerationLightRestore.reconcileEdges(lighting, chunk);
                return nativeLight.get().whenComplete((ready, failure) -> release(lighting, owner, lease));
            }
            Runnable repair = GenerationLightRestore.restoreTask(lighting, chunk);
            GenerationLightRestore.enqueuePreUpdate(lighting, chunk.getPos(), chunk.getBottomY(), () -> {
                dev.kyoki.unbound.worldgen.GenerationLightBatch.flush(lighting);
                // Native queued arrays become the effective field before deciding whether any repair is redundant.
                for (LightType type : LightType.values()) if (lighting.get(type) instanceof ChunkLightProvider<?, ?> provider) provider.doLightUpdates();
                boolean reusable = world != null && lease.usable(RebaseEngine.of(world.getServer()).frameOf(world).state(), chunk.getPos())
                        && fence != null && fence.unchanged(source) && fence.ownsProviders(lighting) && tracked.unbound$savedLight() == lease
                        && lease.usable(frame, chunk.getPos());
                if (!reusable) repair.run();
            });
            return nativeLight.get().whenComplete((ready, failure) -> release(lighting, owner, lease));
        } catch (RuntimeException | Error failure) {
            release(lighting, owner, lease); throw failure;
        }
    }

    private static void release(ServerLightingProvider lighting, Chunk owner, Lease lease) {
        var tracked = (CanonicalSkyLight.Tracked)owner;
        if (tracked.unbound$savedLight() == lease) tracked.unbound$savedLight(null);
        if (lighting instanceof CanonicalSkyLight.GuardTracked guards) guards.unbound$skyGuards().savedLights.remove(owner.getPos().toLong(), lease);
        lease.close();
    }
}
