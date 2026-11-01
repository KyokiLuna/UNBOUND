package dev.kyoki.unbound.worldgen;

import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.LogicalTemperature;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.ChunkRegion;
import net.minecraft.world.WorldView;
import net.minecraft.world.biome.Biome;

/** World-bearing weather queries capture one logical frame without scoping a whole world tick. */
public final class RuntimeTemperature {
    /** Thin access to native temperature modifiers; no replacement of frozen-biome logic. */
    public interface NativeBiome {
        float unbound$computeTemperature(BlockPos pos);
    }
    private record Query(GenerationContext context, boolean canonicalY) { }
    private RuntimeTemperature() { }

    public static boolean doesNotSnow(Biome biome, WorldView world, BlockPos pos) {
        var query = capture(world);
        if (query != null) return doesNotSnow(query.context(), query.canonicalY(), biome, pos);
        return GenerationContext.current() == null ? biome.doesNotSnow(pos)
                : GenerationContext.raw(() -> biome.doesNotSnow(pos));
    }

    public static Biome.Precipitation precipitation(Biome biome, WorldView world, BlockPos pos) {
        var query = capture(world);
        if (query != null) return precipitation(query.context(), query.canonicalY(), biome, pos);
        return GenerationContext.current() == null ? biome.getPrecipitation(pos)
                : GenerationContext.raw(() -> biome.getPrecipitation(pos));
    }

    private static Query capture(WorldView view) {
        ServerWorld world = view instanceof ServerWorld server ? server
                : view instanceof ChunkRegion region ? region.toServerWorld() : null;
        if (world == null || !(world.getChunkManager().getChunkGenerator() instanceof LogicalChunkGenerator generator)) return null;
        var active = GenerationContext.current();
        if (active != null && active.generator() == generator) return new Query(active, active.canonicalY());
        return new Query(generator.context(), false);
    }

    static boolean doesNotSnow(GenerationContext context, boolean canonicalY, Biome biome, BlockPos pos) {
        // Native source coordinates already carry the complete Y on these common paths.
        if (canonicalY || context.frame().originYBlocks().signum() == 0)
            return context.call(() -> context.withCanonicalY(() -> biome.doesNotSnow(pos)));
        var y = context.frame().originYBlocks().add(ExactInteger.of(pos.getY()));
        // Y=0 obtains exactly the native modified base, with the existing logical
        // frozen/simplex hooks, while bypassing the Biome's shared physical cache.
        float base = context.call(() -> context.withCanonicalY(() ->
                ((NativeBiome)(Object)biome).unbound$computeTemperature(pos.withY(0))));
        if (y.compareTo(ExactInteger.of(80)) <= 0) return base >= .15f;
        float noise = (float)(SimplexNoise.sample(context, SimplexNoise.TEMPERATURE,
                pos.getX(), pos.getZ(), 1.0 / 8, false) * 8.0);
        return LogicalTemperature.doesNotSnow(y, base, noise);
    }

    static Biome.Precipitation precipitation(GenerationContext context, boolean canonicalY, Biome biome, BlockPos pos) {
        if (!biome.hasPrecipitation()) return Biome.Precipitation.NONE;
        return doesNotSnow(context, canonicalY, biome, pos) ? Biome.Precipitation.RAIN : Biome.Precipitation.SNOW;
    }
}
