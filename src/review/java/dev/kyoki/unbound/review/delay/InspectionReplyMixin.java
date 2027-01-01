package dev.kyoki.unbound.review.delay;

import dev.kyoki.unbound.review.InspectionDelays;
import java.util.function.Consumer;
import net.minecraft.client.network.DataQueryHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** 1.20.1 DataQueryHandler invokes exactly one consumer, after matching the transaction. */
@Mixin(value = DataQueryHandler.class, remap = false)
abstract class InspectionReplyMixin {
    @Redirect(method = {"handleQueryResponse", "method_1404"}, at = @At(value = "INVOKE", target = "Ljava/util/function/Consumer;accept(Ljava/lang/Object;)V"),
            require = 1, allow = 1)
    private void unbound$holdReply(Consumer<Object> callback, Object nbt) {
        InspectionDelays.reply(() -> callback.accept(nbt));
    }
}
