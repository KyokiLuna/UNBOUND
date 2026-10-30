package dev.kyoki.unbound.worldgen.mixin;

import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.world.ChunkRegion;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.source.BiomeSource;
import net.minecraft.world.biome.source.util.MultiNoiseUtil;
import dev.kyoki.unbound.worldgen.GenerationContext;
import dev.kyoki.unbound.worldgen.GenerationRawSource;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.AbstractExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.List;
import net.minecraft.util.Util;
import net.minecraft.world.gen.chunk.NoiseChunkGenerator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Vanilla queues these two tasks directly on Util's pool rather than the supplied executor. */
@Mixin(NoiseChunkGenerator.class)
public abstract class NoiseExecutorMixin {
    @Redirect(method = {"populateBiomes(Ljava/util/concurrent/Executor;Lnet/minecraft/world/gen/noise/NoiseConfig;Lnet/minecraft/world/gen/chunk/Blender;Lnet/minecraft/world/gen/StructureAccessor;Lnet/minecraft/world/chunk/Chunk;)Ljava/util/concurrent/CompletableFuture;", "populateNoise(Ljava/util/concurrent/Executor;Lnet/minecraft/world/gen/chunk/Blender;Lnet/minecraft/world/gen/noise/NoiseConfig;Lnet/minecraft/world/gen/StructureAccessor;Lnet/minecraft/world/chunk/Chunk;)Ljava/util/concurrent/CompletableFuture;"},
            at = @At(value = "INVOKE", target = "Lnet/minecraft/util/Util;getMainWorkerExecutor()Ljava/util/concurrent/ExecutorService;"))
    private ExecutorService unbound$captureFrame() {
        if (GenerationRawSource.active()) return GenerationRawSource.directExecutor();
        ExecutorService pool = Util.getMainWorkerExecutor();
        GenerationContext context = GenerationContext.current();
        if (context == null) return pool;
        return new AbstractExecutorService() {
            public void execute(Runnable task) { pool.execute(() -> context.run(task)); }
            public void shutdown() { throw new UnsupportedOperationException("Borrowed worker executor"); }
            public List<Runnable> shutdownNow() { throw new UnsupportedOperationException("Borrowed worker executor"); }
            public boolean isShutdown() { return pool.isShutdown(); }
            public boolean isTerminated() { return pool.isTerminated(); }
            public boolean awaitTermination(long timeout, TimeUnit unit) throws InterruptedException { return pool.awaitTermination(timeout, unit); }
        };
    }

    @Redirect(method = "method_38330", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/biome/source/BiomeSource;getBiome(IIILnet/minecraft/world/biome/source/util/MultiNoiseUtil$MultiNoiseSampler;)Lnet/minecraft/registry/entry/RegistryEntry;"))
    private RegistryEntry<Biome> unbound$sourceCarverBiome(BiomeSource source, int x, int y, int z, MultiNoiseUtil.MultiNoiseSampler sampler) {
        GenerationContext context = GenerationContext.current();
        return source.getBiome(x, context == null ? y : y - context.yOffset() / 4, z, sampler);
    }

    @Redirect(method = "populateEntities", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/ChunkRegion;getTopY()I"))
    private int unbound$sourcePopulationTop(ChunkRegion region) {
        GenerationContext context = GenerationContext.current();
        if (context == null) return region.getTopY();
        return context.generator().generationBand().getTopY() - context.yOffset();
    }
}
