package dev.kyoki.unbound.review.delay;

import dev.kyoki.unbound.client.InspectionClipboard;
import dev.kyoki.unbound.review.InspectionDelays;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Preserve the production query ticket, formatter, view checks, native write and readback. */
@Mixin(value = InspectionClipboard.class, remap = false)
abstract class InspectionDeliveryMixin {
    private static final String PUBLISH = "Ldev/kyoki/unbound/client/CoordinateClipboard;publish("
            + "Ljava/util/function/BooleanSupplier;Ljava/util/function/Supplier;Ljava/util/concurrent/Executor;"
            + "Ljava/util/concurrent/Executor;Ljava/util/function/BooleanSupplier;Ljava/util/function/Consumer;"
            + "Ljava/util/function/Supplier;)Ljava/util/concurrent/CompletableFuture;";

    @Inject(method = "begin", at = @At("HEAD"), require = 1, allow = 1)
    private static void unbound$selected(CallbackInfoReturnable<?> result) {
        InspectionDelays.selected();
    }

    @ModifyArg(method = "publish", at = @At(value = "INVOKE", target = PUBLISH), index = 3, require = 1, allow = 1)
    private static Executor unbound$holdWrite(Executor executor) {
        return InspectionDelays.delivery(executor);
    }

    @ModifyArg(method = "publish", at = @At(value = "INVOKE", target = PUBLISH), index = 5, require = 1, allow = 1)
    private static Consumer<String> unbound$observeWrite(Consumer<String> write) {
        return InspectionDelays.observe(write);
    }
}
