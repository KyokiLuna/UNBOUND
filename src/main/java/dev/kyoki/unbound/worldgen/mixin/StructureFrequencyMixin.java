package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.StructurePlacementBridge;

import dev.kyoki.unbound.worldgen.GenerationContext;
import dev.kyoki.unbound.worldgen.LogicalStructures;
import dev.kyoki.unbound.worldgen.LogicalStrongholds;
import net.minecraft.world.gen.chunk.placement.ConcentricRingsStructurePlacement;
import net.minecraft.world.gen.chunk.placement.StructurePlacementCalculator;
import net.minecraft.world.gen.chunk.placement.StructurePlacement;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(StructurePlacement.class)
public abstract class StructureFrequencyMixin implements StructurePlacementBridge {
    @Shadow @Final private int salt;
    @Shadow protected abstract boolean isStartChunk(StructurePlacementCalculator calculator, int x, int z);

    /** StructurePlacement.java:68-75 is the shared call site; retain native frequency/exclusion checks. */
    @Redirect(method = "shouldGenerate", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/gen/chunk/placement/StructurePlacement;isStartChunk(Lnet/minecraft/world/gen/chunk/placement/StructurePlacementCalculator;II)Z"))
    private boolean unbound$logicalRings(StructurePlacement placement, StructurePlacementCalculator calculator, int x, int z) {
        GenerationContext context = GenerationContext.current();
        if (context != null && placement instanceof ConcentricRingsStructurePlacement rings)
            return LogicalStrongholds.isStartChunk(context, rings, x, z);
        return isStartChunk(calculator, x, z);
    }
    @Override public int unbound$salt() { return salt; }
    @Redirect(method = "shouldGenerate", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/gen/chunk/placement/StructurePlacement$FrequencyReductionMethod;shouldGenerate(JIIIF)Z"))
    private boolean unbound$logicalFrequency(StructurePlacement.FrequencyReductionMethod method, long seed, int salt, int x, int z, float frequency) {
        GenerationContext context = GenerationContext.current();
        return context == null ? method.shouldGenerate(seed, salt, x, z, frequency) : LogicalStructures.frequency(context, seed, salt, x, z, frequency);
    }
}
