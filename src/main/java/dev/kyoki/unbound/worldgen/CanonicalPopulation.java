package dev.kyoki.unbound.worldgen;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.block.BlockState;
import net.minecraft.entity.Entity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.ChunkRegion;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.chunk.light.LightingProvider;

/** Runs vanilla creature population on private complete source terrain and returns only new serialized entities. */
public final class CanonicalPopulation {
    private CanonicalPopulation() { }

    public static List<NbtCompound> generate(LogicalChunkGenerator generator, ServerWorld world, GenerationContext source,
            Map<Long, ProtoChunk> merged, ChunkPos center) {
        return source.call(() -> source.withPhysicalY(() -> generate(generator, world, source, merged, center,
                CanonicalLighting.solveProvider(center, merged, world.getDimension().hasSkyLight()))));
    }

    static List<NbtCompound> generate(LogicalChunkGenerator generator, ServerWorld world, GenerationContext source,
                                      CanonicalLighting.Completed completed) {
        return source.call(() -> source.withPhysicalY(() -> generate(generator, world, source,
                completed.populationTerrain(), completed.center(), completed.populationLighting())));
    }

    private static List<NbtCompound> generate(LogicalChunkGenerator generator, ServerWorld world, GenerationContext source,
            Map<Long, ProtoChunk> merged, ChunkPos center, LightingProvider lighting) {
        if (source.generator() != generator || source.frame().originYBlocks().signum() != 0)
            throw new IllegalArgumentException("Canonical population requires the generator's source-Y-zero context");
        return source.call(() -> source.withPhysicalY(() -> {
            ProtoChunk middle = merged.get(center.toLong());
            if (middle == null || merged.size() != 9) throw new IllegalArgumentException("Canonical population requires three-by-three private source chunks");
            List<Chunk> ordered = new ArrayList<>(9);
            List<List<NbtCompound>> before = new ArrayList<>(9);
            for (int z = -1; z <= 1; z++) for (int x = -1; x <= 1; x++) {
                ProtoChunk chunk = merged.get(ChunkPos.toLong(center.x + x, center.z + z));
                if (chunk == null || chunk.getBottomY() != middle.getBottomY() || chunk.getHeight() != middle.getHeight())
                    throw new IllegalArgumentException("Canonical population source bounds disagree");
                ordered.add(chunk);
                before.add(chunk.getEntities().stream().map(NbtCompound::copy).toList());
            }
            ChunkRegion region = new ChunkRegion(world, ordered, ChunkStatus.SPAWN, -1) {
                @Override public net.minecraft.world.LocalDifficulty getLocalDifficulty(BlockPos pos) {
                    return GenerationEnvironment.difficulty(getDifficulty());
                }
                @Override public float getMoonSize() { return GenerationEnvironment.moonSize(); }
                @Override public int getBottomY() { return middle.getBottomY(); }
                @Override public int getHeight() { return middle.getHeight(); }
                @Override public LightingProvider getLightingProvider() { return lighting; }
                @Override public boolean needsBlending(ChunkPos pos, int radius) { return false; }
                @Override public boolean spawnEntity(Entity entity) {
                    ChunkPos pos = entity.getChunkPos();
                    ProtoChunk target = merged.get(pos.toLong());
                    if (target == null) throw new IllegalStateException("Native population escaped its private source neighborhood");
                    target.addEntity(entity);
                    return true;
                }
                @Override public boolean setBlockState(BlockPos pos, BlockState state, int flags, int maxDepth) {
                    throw new IllegalStateException("Vanilla creature population attempted an unexpected terrain mutation");
                }
            };
            generator.runNativePopulation(source, region);
            List<NbtCompound> added = new ArrayList<>();
            for (int i = 0; i < ordered.size(); i++) {
                var remaining = new ArrayList<>(before.get(i));
                for (NbtCompound nbt : ((ProtoChunk)ordered.get(i)).getEntities())
                    if (!remaining.remove(nbt)) added.add(nbt.copy());
                if (!remaining.isEmpty()) throw new IllegalStateException("Population removed pre-existing generated entities");
            }
            return List.copyOf(added);
        }));
    }
}
