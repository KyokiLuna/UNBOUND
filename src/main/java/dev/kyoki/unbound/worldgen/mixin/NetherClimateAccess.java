package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.NetherClimate;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.source.MultiNoiseBiomeSource;
import net.minecraft.world.biome.source.util.MultiNoiseUtil;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(MultiNoiseBiomeSource.class)
interface NetherClimateAccess extends NetherClimate.Access {
    @Override @Invoker("getBiomeEntries") MultiNoiseUtil.Entries<RegistryEntry<Biome>> unbound$netherEntries();
}
