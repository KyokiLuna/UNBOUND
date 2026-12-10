package dev.kyoki.unbound.perf;

import com.google.gson.JsonObject;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ChunkStatus;
import dev.kyoki.unbound.worldgen.LogicalChunkGenerator;

/** Test-only native pipeline observation; inactive outside an explicitly measured FULL request. */
public final class NativeGenerationProbe {
    private static volatile Measurement active;
    private NativeGenerationProbe() { }

    public static final class Measurement {
        final ServerWorld world;
        final int x, z;
        public final AtomicLong targetNoise = new AtomicLong();
        public final ConcurrentHashMap<String, AtomicLong> stages = new ConcurrentHashMap<>();
        private final ConcurrentHashMap<Long, AtomicLong> publicNoiseChunks = new ConcurrentHashMap<>();
        private final ConcurrentHashMap<Long, AtomicLong> privateNoiseChunks = new ConcurrentHashMap<>();
        private final ConcurrentHashMap<Long, AtomicLong> privateBiomeChunks = new ConcurrentHashMap<>();
        private final ConcurrentHashMap<Long, AtomicLong> privateFeatureChunks = new ConcurrentHashMap<>();
        private final java.util.Set<Long> privateGenerationWorkers = ConcurrentHashMap.newKeySet();
        Measurement(ServerWorld world, int x, int z) { this.world = world; this.x = x; this.z = z; }
        public JsonObject result() {
            JsonObject result = new JsonObject(), counts = new JsonObject();
            result.addProperty("target_noise_calls", targetNoise.get());
            stages.forEach((stage, count) -> counts.addProperty(stage, count.get()));
            result.add("generation_stage_calls", counts);
            result.addProperty("private_generation_workers", privateGenerationWorkers.size());
            result.add("public_noise_chunk_calls", addresses(publicNoiseChunks));
            result.add("private_noise_chunk_calls", addresses(privateNoiseChunks));
            result.add("private_biomes_chunk_calls", addresses(privateBiomeChunks));
            result.add("private_features_chunk_calls", addresses(privateFeatureChunks));
            return result;
        }

        private static JsonObject addresses(ConcurrentHashMap<Long, AtomicLong> chunks) {
            JsonObject result = new JsonObject();
            chunks.entrySet().stream().sorted(java.util.Map.Entry.comparingByKey()).forEach(entry -> {
                ChunkPos position = new ChunkPos(entry.getKey());
                result.addProperty(position.x + "," + position.z, entry.getValue().get());
            });
            return result;
        }
    }

    public static Measurement begin(ServerWorld world, int x, int z) {
        if (active != null) throw new IllegalStateException("Overlapping benchmark requests");
        return active = new Measurement(world, x, z);
    }

    public static void end(Measurement measurement) { if (active == measurement) active = null; }

    public static void generated(ServerWorld world, ChunkStatus status, Chunk chunk) {
        Measurement measurement = active;
        if (measurement == null || world != measurement.world) return;
        measurement.stages.computeIfAbsent(status.toString(), ignored -> new AtomicLong()).incrementAndGet();
        if (status == ChunkStatus.NOISE) {
            measurement.publicNoiseChunks.computeIfAbsent(chunk.getPos().toLong(), ignored -> new AtomicLong()).incrementAndGet();
            if (chunk.getPos().x == measurement.x && chunk.getPos().z == measurement.z) measurement.targetNoise.incrementAndGet();
        }
    }

    /** Private preparation bypasses ChunkStatus and must still invalidate a saved-reload measurement. */
    public static void generatedPrivate(LogicalChunkGenerator generator, String stage) {
        generatedPrivate(generator, stage, null);
    }

    public static void countPrivate(LogicalChunkGenerator generator, String stage, long count) {
        Measurement measurement = active;
        if (count > 0 && measurement != null && measurement.world.getChunkManager().getChunkGenerator() == generator)
            measurement.stages.computeIfAbsent(stage, ignored -> new AtomicLong()).addAndGet(count);
    }

    public static void generatedPrivate(LogicalChunkGenerator generator, String stage, Chunk chunk) {
        Measurement measurement = active;
        if (measurement != null && measurement.world.getChunkManager().getChunkGenerator() == generator) {
            measurement.stages.computeIfAbsent(stage, ignored -> new AtomicLong()).incrementAndGet();
            if (chunk != null) {
                var addresses = switch (stage) {
                    case "private_noise" -> measurement.privateNoiseChunks;
                    case "private_biomes" -> measurement.privateBiomeChunks;
                    case "private_features" -> measurement.privateFeatureChunks;
                    default -> null;
                };
                if (addresses != null) {
                    addresses.computeIfAbsent(chunk.getPos().toLong(), ignored -> new AtomicLong()).incrementAndGet();
                    Thread worker = Thread.currentThread();
                    if (worker.getName().startsWith("Worker-Main-")) measurement.privateGenerationWorkers.add(worker.getId());
                }
            }
        }
    }
}
