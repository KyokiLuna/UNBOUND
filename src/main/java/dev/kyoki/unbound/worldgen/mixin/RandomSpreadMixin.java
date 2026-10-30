package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.StructurePlacementBridge;

import dev.kyoki.unbound.worldgen.GenerationContext;
import dev.kyoki.unbound.worldgen.LogicalStructures;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.gen.chunk.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.gen.chunk.placement.StructurePlacement;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(RandomSpreadStructurePlacement.class)
public abstract class RandomSpreadMixin {
    @Inject(method = "getStartChunk", at = @At("HEAD"), cancellable = true)
    private void unbound$logicalCell(long seed, int x, int z, CallbackInfoReturnable<ChunkPos> cir) {
        GenerationContext context = GenerationContext.current();
        if (context != null) cir.setReturnValue(LogicalStructures.start(context, seed, (RandomSpreadStructurePlacement)(Object)this, x, z,
                ((StructurePlacementBridge)this).unbound$salt()));
    }
}
