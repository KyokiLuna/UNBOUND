package dev.kyoki.unbound.worldgen;

import dev.kyoki.unbound.pager.mc.CanonicalSkyLight;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.chunk.WrapperProtoChunk;
import net.minecraft.world.chunk.light.LightingProvider;

/** Fresh imports share only the enclosing native PRE/update/POST invocation, never a later batch. */
public final class GenerationLightBatch {
    private static final ThreadLocal<Batch> ACTIVE = new ThreadLocal<>();
    private GenerationLightBatch() { }

    private static final class Batch {
        final LightingProvider lighting;
        List<GenerationLightRestore.Bounds> pending;
        Batch(LightingProvider lighting) { this.lighting = lighting; }
    }

    /** Ordinary worlds retain the native call without allocating a scope or inspecting storage. */
    public static void run(LightingProvider lighting, Runnable nativeBatch) {
        var world = lighting instanceof CanonicalSkyLight.GuardTracked guards ? guards.unbound$skyWorld() : null;
        if (world == null || world.getChunkManager() == null
                || !(world.getChunkManager().getChunkGenerator() instanceof LogicalChunkGenerator)) {
            nativeBatch.run(); return;
        }
        scoped(lighting, nativeBatch);
    }

    /** Kept package-private so native-provider tests exercise the same scope without a live server. */
    static void scoped(LightingProvider lighting, Runnable nativeBatch) {
        Batch previous = ACTIVE.get();
        ACTIVE.set(new Batch(lighting));
        try { nativeBatch.run(); }
        finally { ACTIVE.set(previous); }
    }

    static void projected(LightingProvider lighting, Chunk target, GenerationLightRestore.Bounds bounds,
            Runnable sourceSetup, Runnable immediate) {
        Batch batch = ACTIVE.get();
        // A mutable/loaded recipient may receive real edits between imports. Its original
        // immediate ordering must not be moved across any other PRE task.
        boolean fresh = batch != null && batch.lighting == lighting && target instanceof ProtoChunk
                && !(target instanceof WrapperProtoChunk) && !target.getStatus().isAtLeast(ChunkStatus.FULL);
        if (!fresh) flush(lighting);
        sourceSetup.run();
        if (!fresh) immediate.run();
        else {
            if (batch.pending == null) batch.pending = new ArrayList<>();
            batch.pending.add(bounds);
        }
    }

    /** Before native solve/POST, a saved certificate check, or retirement of native geometry. */
    public static void flush(LightingProvider lighting) {
        Batch batch = ACTIVE.get();
        if (batch == null || batch.lighting != lighting || batch.pending == null) return;
        var pending = batch.pending;
        batch.pending = null; // Failure/reentry cannot replay a partly applied group.
        GenerationLightRestore.reconcileProjectedBatch(lighting, pending);
    }
}
