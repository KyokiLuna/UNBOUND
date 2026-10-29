package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.GenerationContext;
import dev.kyoki.unbound.worldgen.LogicalStructures;
import net.minecraft.world.gen.chunk.placement.StructurePlacement;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(StructurePlacement.class)
public abstract class StructureFrequencyMixin {
    @Redirect(method = "shouldGenerate", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/gen/chunk/placement/StructurePlacement$FrequencyReductionMethod;shouldGenerate(JIIIF)Z"))
    private boolean unbound$logicalFrequency(StructurePlacement.FrequencyReductionMethod method, long seed, int salt, int x, int z, float frequency) {
        GenerationContext context = GenerationContext.current();
        return context == null ? method.shouldGenerate(seed, salt, x, z, frequency) : LogicalStructures.frequency(context, seed, salt, x, z, frequency);
    }
}
