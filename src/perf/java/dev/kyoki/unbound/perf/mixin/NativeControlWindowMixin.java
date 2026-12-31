package dev.kyoki.unbound.perf.mixin;

import dev.kyoki.unbound.worldgen.DimensionAdapter;
import net.minecraft.registry.DynamicRegistryManager;
import net.minecraft.registry.RegistryKey;
import net.minecraft.world.World;
import net.minecraft.world.dimension.DimensionOptions;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Keep the embedded native diagnostic controls native. The separate pristine JVM has no production mod. */
@Mixin(value = DimensionAdapter.class, remap = false)
abstract class NativeControlWindowMixin {
    @Inject(method = "select", at = @At("HEAD"), cancellable = true)
    private static void unbound$nativeControl(RegistryKey<World> id, DimensionOptions authored,
            DimensionOptions window, DynamicRegistryManager manager,
            CallbackInfoReturnable<DimensionAdapter.Selection> cir) {
        // The rendered comparison stages both sides in native Normal before entering the measured worlds.
        if (id.getValue().getNamespace().equals("unbound_vanilla_perf")
                || id == World.OVERWORLD && System.getProperty("unbound.perf.mode", "").startsWith("client-"))
            cir.setReturnValue(new DimensionAdapter.Selection(null, "", "native benchmark control"));
    }
}
