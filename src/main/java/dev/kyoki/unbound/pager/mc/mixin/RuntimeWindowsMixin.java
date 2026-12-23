package dev.kyoki.unbound.pager.mc.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import com.mojang.serialization.Lifecycle;
import dev.kyoki.unbound.pager.mc.RuntimeWindows;
import net.minecraft.registry.MutableRegistry;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.RegistryLoader;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.world.dimension.DimensionType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(RegistryLoader.class)
abstract class RuntimeWindowsMixin {
    private static final String UNBOUND_LOAD = "load(Lnet/minecraft/registry/RegistryOps$RegistryInfoGetter;Lnet/minecraft/resource/ResourceManager;"
            + "Lnet/minecraft/registry/RegistryKey;Lnet/minecraft/registry/MutableRegistry;Lcom/mojang/serialization/Decoder;Ljava/util/Map;)V";

    @WrapOperation(method = UNBOUND_LOAD, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/registry/MutableRegistry;add(Lnet/minecraft/registry/RegistryKey;Ljava/lang/Object;Lcom/mojang/serialization/Lifecycle;)Lnet/minecraft/registry/entry/RegistryEntry$Reference;"),
            require = 1, allow = 1)
    private static <T> RegistryEntry.Reference<T> unbound$rememberType(MutableRegistry<T> registry, RegistryKey<T> id, T value,
            Lifecycle lifecycle, Operation<RegistryEntry.Reference<T>> original, @Share("windows") LocalRef<RuntimeWindows> windows) {
        var result = original.call(registry, id, value, lifecycle);
        if (value instanceof DimensionType type && RegistryKeys.DIMENSION_TYPE.equals(registry.getKey())) {
            if (windows.get() == null) windows.set(new RuntimeWindows());
            windows.get().collect(id.getValue(), type);
        }
        return result;
    }

    @Inject(method = UNBOUND_LOAD, at = @At("RETURN"), require = 1)
    private static void unbound$appendWindows(CallbackInfo ci, @Local(argsOnly = true) MutableRegistry<DimensionType> types,
            @Share("windows") LocalRef<RuntimeWindows> windows) {
        if (windows.get() != null) windows.get().append(types);
    }
}
