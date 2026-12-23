package dev.kyoki.unbound.worldgen.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.kyoki.unbound.worldgen.SingleBiomeEditor;
import java.util.Optional;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKey;
import net.minecraft.world.dimension.DimensionOptions;
import net.minecraft.world.gen.WorldPreset;
import net.minecraft.world.gen.WorldPresets;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(WorldPresets.class)
abstract class SingleBiomeRecreateMixin {
    @ModifyReturnValue(method = "getWorldPreset", at = @At("RETURN"))
    private static Optional<RegistryKey<WorldPreset>> unbound$restoreEditor(Optional<RegistryKey<WorldPreset>> vanilla,
            Registry<DimensionOptions> dimensions) {
        return SingleBiomeEditor.recreate(dimensions, vanilla);
    }
}
