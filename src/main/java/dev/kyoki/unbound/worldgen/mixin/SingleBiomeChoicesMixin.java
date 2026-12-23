package dev.kyoki.unbound.worldgen.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.kyoki.unbound.worldgen.SingleBiomeEditor;
import java.util.stream.Stream;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.world.biome.Biome;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(targets = "net.minecraft.client.gui.screen.CustomizeBuffetLevelScreen$BuffetBiomesListWidget")
abstract class SingleBiomeChoicesMixin {
    @ModifyExpressionValue(method = "<init>", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/registry/Registry;streamEntries()Ljava/util/stream/Stream;"))
    private Stream<RegistryEntry.Reference<Biome>> unbound$hideStartupBiome(Stream<RegistryEntry.Reference<Biome>> original) {
        return SingleBiomeEditor.choices(original);
    }
}
