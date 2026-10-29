package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.GenerationContext;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.world.ChunkRegion;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.source.BiomeSource;
import net.minecraft.world.biome.source.util.MultiNoiseUtil;
import net.minecraft.world.gen.chunk.NoiseChunkGenerator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Canonical biome-selection heights are independent of the visible physical slab. */
@Mixin(NoiseChunkGenerator.class)
public abstract class GenerationBiomeYMixin {
    @Redirect(method = "method_38330", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/biome/source/BiomeSource;getBiome(IIILnet/minecraft/world/biome/source/util/MultiNoiseUtil$MultiNoiseSampler;)Lnet/minecraft/registry/entry/RegistryEntry;"))
    private RegistryEntry<Biome> unbound$sourceCarverBiome(BiomeSource source, int x, int y, int z, MultiNoiseUtil.MultiNoiseSampler sampler) {
        GenerationContext context = GenerationContext.current();
        return source.getBiome(x, context == null ? y : y - context.yOffset() / 4, z, sampler);
    }

    @Redirect(method = "populateEntities", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/ChunkRegion;getTopY()I"))
    private int unbound$sourcePopulationTop(ChunkRegion region) {
        GenerationContext context = GenerationContext.current();
        if (context == null) return region.getTopY();
        var shape = context.generator().settings().value().generationShapeConfig();
        return shape.minimumY() + shape.height() - context.yOffset();
    }
}
