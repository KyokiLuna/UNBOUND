package dev.kyoki.unbound.worldgen.mixin;

import com.mojang.datafixers.util.Pair;
import dev.kyoki.unbound.worldgen.LogicalBiomeQueries;
import java.util.function.Predicate;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldView;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.source.BiomeSource;
import net.minecraft.world.biome.source.util.MultiNoiseUtil;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(ServerWorld.class)
public abstract class ServerBiomeQueryMixin {
    @Redirect(method = "getGeneratorStoredBiome", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/world/biome/source/BiomeSource;getBiome(IIILnet/minecraft/world/biome/source/util/MultiNoiseUtil$MultiNoiseSampler;)Lnet/minecraft/registry/entry/RegistryEntry;"))
    private RegistryEntry<Biome> unbound$stored(BiomeSource source, int x, int y, int z, MultiNoiseUtil.MultiNoiseSampler sampler) {
        var world = (ServerWorld)(Object)this;
        return LogicalBiomeQueries.stored(world, world.getChunkManager().getChunkGenerator(), source, x, y, z, sampler);
    }

    @Redirect(method = "locateBiome", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/world/biome/source/BiomeSource;locateBiome(Lnet/minecraft/util/math/BlockPos;IIILjava/util/function/Predicate;Lnet/minecraft/world/biome/source/util/MultiNoiseUtil$MultiNoiseSampler;Lnet/minecraft/world/WorldView;)Lcom/mojang/datafixers/util/Pair;"))
    private Pair<BlockPos, RegistryEntry<Biome>> unbound$locate(BiomeSource source, BlockPos origin, int radius,
            int horizontalInterval, int verticalInterval, Predicate<RegistryEntry<Biome>> predicate,
            MultiNoiseUtil.MultiNoiseSampler sampler, WorldView view) {
        var world = (ServerWorld)(Object)this;
        return LogicalBiomeQueries.locate(world, world.getChunkManager().getChunkGenerator(), source, origin, radius,
                horizontalInterval, verticalInterval, predicate, sampler, view);
    }
}
