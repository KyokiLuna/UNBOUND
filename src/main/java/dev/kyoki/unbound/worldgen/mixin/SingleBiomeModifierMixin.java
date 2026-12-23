package dev.kyoki.unbound.worldgen.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.kyoki.unbound.worldgen.SingleBiomeEditor;
import net.minecraft.client.gui.screen.world.LevelScreenProvider;
import net.minecraft.client.world.GeneratorOptionsHolder;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.world.biome.Biome;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(LevelScreenProvider.class)
public interface SingleBiomeModifierMixin {
    @ModifyReturnValue(method = "createModifier(Lnet/minecraft/registry/entry/RegistryEntry;)Lnet/minecraft/client/world/GeneratorOptionsHolder$RegistryAwareModifier;",
            at = @At("RETURN"))
    private static GeneratorOptionsHolder.RegistryAwareModifier unbound$selectBiome(
            GeneratorOptionsHolder.RegistryAwareModifier vanilla, RegistryEntry<Biome> biome) {
        return SingleBiomeEditor.select(vanilla, biome);
    }
}
