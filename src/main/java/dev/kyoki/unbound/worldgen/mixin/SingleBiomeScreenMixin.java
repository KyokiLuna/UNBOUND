package dev.kyoki.unbound.worldgen.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.kyoki.unbound.worldgen.SingleBiomeEditor;
import net.minecraft.client.gui.screen.CustomizeBuffetLevelScreen;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.world.GeneratorOptionsHolder;
import net.minecraft.world.gen.chunk.ChunkGenerator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(CustomizeBuffetLevelScreen.class)
abstract class SingleBiomeScreenMixin {
    @ModifyExpressionValue(method = "<init>", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/world/dimension/DimensionOptionsRegistryHolder;getChunkGenerator()Lnet/minecraft/world/gen/chunk/ChunkGenerator;"))
    private ChunkGenerator unbound$displayPlayedBiome(ChunkGenerator original, Screen parent, GeneratorOptionsHolder options) {
        return SingleBiomeEditor.displayed(options.selectedDimensions(), original);
    }
}
