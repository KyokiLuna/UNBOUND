package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.CanonicalLighting;
import java.util.concurrent.CompletableFuture;
import net.minecraft.server.world.ServerLightingProvider;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.light.LightingProvider;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Source AIR rows join the same native per-column PRE/update/POST initializer barrier. */
@Mixin(ServerLightingProvider.class)
public abstract class NativeCompleteBandInitializeMixin {
    @Inject(method = "initializeLight", at = @At("HEAD"))
    private void unbound$readyCompleteSource(Chunk chunk, boolean excludeBlocks,
            CallbackInfoReturnable<CompletableFuture<Chunk>> ci) {
        CanonicalLighting.initializeCompleteBand((LightingProvider)(Object)this, chunk);
    }
}
