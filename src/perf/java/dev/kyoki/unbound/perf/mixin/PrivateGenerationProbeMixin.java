package dev.kyoki.unbound.perf.mixin;

import dev.kyoki.unbound.perf.NativeGenerationProbe;
import dev.kyoki.unbound.worldgen.GenerationRawSource;
import dev.kyoki.unbound.worldgen.LogicalChunkGenerator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Includes work which the production private-stage path performs outside ChunkStatus tasks. */
@Mixin(LogicalChunkGenerator.class)
abstract class PrivateGenerationProbeMixin {
    @Inject(method = "populateNoise", at = @At("HEAD"))
    private void unbound$privateNoise(CallbackInfoReturnable<?> result) {
        if (GenerationRawSource.active()) NativeGenerationProbe.generatedPrivate((LogicalChunkGenerator)(Object)this, "private_noise");
    }

    @Inject(method = "unpublishedWindow", at = @At("HEAD"))
    private void unbound$privateWindow(CallbackInfoReturnable<?> result) {
        NativeGenerationProbe.generatedPrivate((LogicalChunkGenerator)(Object)this, "private_window");
    }
}
