package dev.kyoki.unbound.review.delay;

import dev.kyoki.unbound.network.CoordinateUpload;
import dev.kyoki.unbound.review.PasteDelays;
import dev.kyoki.unbound.spatial.GameplayPosition;
import java.util.Optional;
import java.util.function.BiConsumer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import com.llamalad7.mixinextras.sugar.Local;

/** Only registered by the private clipboard package. Preserve the real decode and server executor. */
@Mixin(targets = "dev.kyoki.unbound.network.PasteSession", remap = false)
abstract class PasteDeliveryMixin {
    @ModifyArg(method = "accept", at = @At(value = "INVOKE",
            target = "Ljava/util/concurrent/CompletableFuture;whenCompleteAsync(Ljava/util/function/BiConsumer;Ljava/util/concurrent/Executor;)Ljava/util/concurrent/CompletableFuture;"),
            index = 0, require = 1, allow = 1)
    private BiConsumer<Optional<GameplayPosition>, Throwable> unbound$delayDecoded(
            BiConsumer<Optional<GameplayPosition>, Throwable> deliver, @Local(argsOnly = true) CoordinateUpload.Frame frame) {
        return PasteDelays.intercept(frame, deliver);
    }
}
