package dev.kyoki.unbound.perf.mixin;

import com.mojang.serialization.Lifecycle;
import java.util.List;
import net.minecraft.registry.DynamicRegistryManager;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.SimpleRegistry;
import net.minecraft.server.SaveLoading;
import net.minecraft.world.dimension.DimensionOptions;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Same GameTest datapack admission as the existing fixture, narrowed to native benchmark worlds. */
@Mixin(SaveLoading.class)
public abstract class NativeParityDimensionsMixin {
    @ModifyVariable(method = "load", at = @At("HEAD"), argsOnly = true)
    private static <D> SaveLoading.LoadContextSupplier<D> unbound$nativePerformanceDimensions(SaveLoading.LoadContextSupplier<D> original) {
        return context -> {
            var loaded = original.get(context);
            Registry<DimensionOptions> base = loaded.dimensionsRegistryManager().get(RegistryKeys.DIMENSION);
            Registry<DimensionOptions> datapack = context.dimensionsRegistryManager().get(RegistryKeys.DIMENSION);
            var merged = new SimpleRegistry<DimensionOptions>(RegistryKeys.DIMENSION, Lifecycle.stable());
            for (var key : base.getKeys()) merged.add(key, base.get(key), base.getEntryLifecycle(base.get(key)));
            for (var key : datapack.getKeys())
                if (key.getValue().getNamespace().equals("unbound_vanilla_perf") && !merged.contains(key))
                    merged.add(key, datapack.get(key), Lifecycle.stable());
            return new SaveLoading.LoadContext<>(loaded.extraData(), new DynamicRegistryManager.ImmutableImpl(List.of(merged.freeze())).toImmutable());
        };
    }
}
