package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.GenerationContext;
import dev.kyoki.unbound.worldgen.LogicalStrongholds;
import net.minecraft.world.gen.chunk.placement.ConcentricRingsStructurePlacement;
import net.minecraft.world.gen.chunk.placement.StructurePlacementCalculator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ConcentricRingsStructurePlacement.class)
public abstract class StrongholdPlacementMixin {
    @Inject(method = "isStartChunk", at = @At("HEAD"), cancellable = true)
    private void unbound$logicalCandidate(StructurePlacementCalculator calculator, int chunkX, int chunkZ, CallbackInfoReturnable<Boolean> cir) {
        GenerationContext context = GenerationContext.current();
        if (context != null) cir.setReturnValue(LogicalStrongholds.isStartChunk(context, (ConcentricRingsStructurePlacement) (Object) this, chunkX, chunkZ));
    }
}
