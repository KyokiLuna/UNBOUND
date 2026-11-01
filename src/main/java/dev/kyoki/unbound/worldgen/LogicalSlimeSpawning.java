package dev.kyoki.unbound.worldgen;

import dev.kyoki.unbound.spatial.GenerationChunkPosition;
import dev.kyoki.unbound.spatial.SlimeSpawnRules;
import java.util.function.Supplier;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.SpawnReason;
import net.minecraft.entity.mob.SlimeEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.random.ChunkRandom;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.ChunkRegion;
import net.minecraft.world.WorldAccess;

/** One captured runtime predicate: native branch order and physical geometry remain vanilla's. */
public final class LogicalSlimeSpawning {
    private static final long SLIME_SALT = 0x534c494d4543484bL;
    private static final ThreadLocal<Query> CURRENT = new ThreadLocal<>();
    private record Query(GenerationContext context, WorldAccess world, BlockPos pos, boolean sourceY) { }
    private LogicalSlimeSpawning() { }

    /** Null leaves the original native invocation in charge, including the recursive scoped invocation. */
    public static Boolean intercept(EntityType<SlimeEntity> type, WorldAccess view, SpawnReason reason, BlockPos pos, Random random) {
        var active = CURRENT.get();
        if (active != null && active.world() == view && active.pos().equals(pos)) return null;
        ServerWorld world = view instanceof ServerWorld server ? server : view instanceof ChunkRegion region ? region.toServerWorld() : null;
        if (world == null || !(world.getChunkManager().getChunkGenerator() instanceof LogicalChunkGenerator generator)
                || !generator.owns(world)) return null;
        var captured = GenerationContext.current();
        boolean sourceY = captured != null && captured.generator() == generator && captured.canonicalY();
        GenerationContext context = captured != null && captured.generator() == generator ? captured : generator.context();
        return inContext(context, sourceY, view, pos, () -> SlimeEntity.canSpawn(type, view, reason, pos, random));
    }

    static boolean inContext(GenerationContext context, boolean sourceY, WorldAccess world, BlockPos pos, Supplier<Boolean> nativePredicate) {
        var previous = CURRENT.get(); CURRENT.set(new Query(context, world, pos.toImmutable(), sourceY));
        try { return context.call(() -> sourceY ? context.withCanonicalY(nativePredicate) : context.withPhysicalY(nativePredicate)); }
        finally { CURRENT.set(previous); }
    }

    public static int height(WorldAccess world, BlockPos pos) {
        var query = CURRENT.get();
        return query != null && query.world() == world && query.pos().equals(pos)
                ? SlimeSpawnRules.heightBand(query.context().frame().verticalOrigin(), pos.getY(), query.sourceY()) : pos.getY();
    }

    public static Random random(WorldAccess world, int chunkX, int chunkZ, long seed, long scrambler) {
        var query = CURRENT.get();
        return query != null && query.world() == world ? slimeRandom(query.context(), chunkX, chunkZ, seed, scrambler)
                : ChunkRandom.getSlimeRandom(chunkX, chunkZ, seed, scrambler);
    }

    static Random slimeRandom(GenerationContext context, int chunkX, int chunkZ, long seed, long scrambler) {
        var logical = GenerationChunkPosition.query(chunkX, chunkZ).logical(context.frame().origin());
        var nativeChart = SlimeSpawnRules.nativeChart(logical);
        if (nativeChart != null) return ChunkRandom.getSlimeRandom(nativeChart.x(), nativeChart.z(), seed, scrambler);
        return Random.create(context.columnSeed(seed, SLIME_SALT ^ scrambler, Math.multiplyExact(chunkX, 16), Math.multiplyExact(chunkZ, 16)));
    }
}
