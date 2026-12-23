package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.LogicalCheckerboardSource;
import net.minecraft.registry.entry.RegistryEntryList;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.source.CheckerboardBiomeSource;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(CheckerboardBiomeSource.class)
abstract class CheckerboardSourceAccess implements LogicalCheckerboardSource.Authored {
    @Shadow @Final private RegistryEntryList<Biome> biomeArray;
    @Shadow @Final private int scale;

    @Override public RegistryEntryList<Biome> unbound$orderedBiomes() { return biomeArray; }
    @Override public int unbound$scale() { return scale; }
}
