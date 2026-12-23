package dev.kyoki.unbound.perf.mixin;

import dev.kyoki.unbound.worldgen.NoiseDimensionAdapter;
import net.minecraft.util.Identifier;
import net.minecraft.world.dimension.DimensionOptions;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Keep the embedded native diagnostic controls native. The separate pristine JVM has no production mod. */
@Mixin(value = NoiseDimensionAdapter.class, remap = false)
abstract class NativeControlWindowMixin {
    @Inject(method = "select", at = @At("HEAD"), cancellable = true)
    private static void unbound$nativeControl(Identifier id, DimensionOptions options,
            CallbackInfoReturnable<NoiseDimensionAdapter.Selection> cir) {
        if (id.getNamespace().equals("unbound_vanilla_perf"))
            cir.setReturnValue(new NoiseDimensionAdapter.Selection(null, "", "native benchmark control"));
    }
}
