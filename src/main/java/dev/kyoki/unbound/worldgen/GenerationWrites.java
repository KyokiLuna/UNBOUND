package dev.kyoki.unbound.worldgen;

import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;
import net.minecraft.block.BlockState;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.ProtoChunk;

/** Captures native section writes, including deliberate restoration to the original block state. */
public final class GenerationWrites {
    /** Non-owning eligibility bit: unregistered terrain writes need no recorder TLS lookup. */
    public interface Section {
        void unbound$enableFeatureWrites();
        boolean unbound$hasFeatureWrites();
    }
    private static final ThreadLocal<GenerationWrites> CURRENT = new ThreadLocal<>();
    private final Map<ChunkSection, Location> locations = new IdentityHashMap<>();
    private final Map<Long, LinkedHashMap<BlockPos, BlockState>> writes = new HashMap<>();
    private record Location(int x, int y, int z) { }

    public void register(ProtoChunk chunk) {
        int x = chunk.getPos().getStartX(), z = chunk.getPos().getStartZ();
        for (int i = 0; i < chunk.getSectionArray().length; i++) {
            var location = new Location(x, chunk.getBottomY() + i * 16, z);
            Location previous = locations.putIfAbsent(chunk.getSectionArray()[i], location);
            if (previous != null && !previous.equals(location)) throw new IllegalArgumentException("A feature section has two physical addresses");
            ((Section)chunk.getSectionArray()[i]).unbound$enableFeatureWrites();
        }
    }

    public <T> T call(Supplier<T> action) {
        GenerationWrites previous = CURRENT.get();
        CURRENT.set(this);
        try { return action.get(); }
        finally { CURRENT.set(previous); }
    }

    /** Called by the thin five-argument ChunkSection.setBlockState hook used by native ores and ordinary placement. */
    public static void record(ChunkSection section, int x, int y, int z, BlockState state) {
        GenerationWrites recorder = CURRENT.get();
        if (recorder == null) return;
        Location location = recorder.locations.get(section);
        if (location == null) return; // Canonical raw-source construction is not an owner mutation.
        if (x < 0 || x >= 16 || y < 0 || y >= 16 || z < 0 || z >= 16) throw new IllegalArgumentException("Write is outside a chunk section");
        BlockPos pos = new BlockPos(location.x() + x, location.y() + y, location.z() + z);
        recorder.writes.computeIfAbsent(ChunkPos.toLong(pos), ignored -> new LinkedHashMap<>()).put(pos, Objects.requireNonNull(state));
    }

    /** Stable first-write order with the final intended value at each position, independent of later recorder mutation. */
    public Map<BlockPos, BlockState> intents(long chunkPos) {
        var recorded = writes.get(chunkPos);
        return recorded == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(recorded));
    }
}
