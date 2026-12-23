package dev.kyoki.unbound.worldgen.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.kyoki.unbound.worldgen.SuperflatTerrain;
import net.minecraft.client.gui.screen.world.CreateWorldScreen;
import net.minecraft.client.gui.screen.world.LevelScreenProvider;
import net.minecraft.client.world.GeneratorOptionsHolder;
import net.minecraft.world.gen.chunk.FlatChunkGeneratorConfig;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(LevelScreenProvider.class)
public interface SuperflatScreenMixin {
    // The pinned flat-screen factory is a synthetic lambda in WORLD_PRESET_TO_SCREEN_PROVIDER.
    @ModifyExpressionValue(method = "method_41863", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/world/gen/chunk/FlatChunkGenerator;getConfig()Lnet/minecraft/world/gen/chunk/FlatChunkGeneratorConfig;"))
    private static FlatChunkGeneratorConfig unbound$editCopy(FlatChunkGeneratorConfig original, CreateWorldScreen parent,
            GeneratorOptionsHolder options) {
        return SuperflatTerrain.editor(original, options.getCombinedRegistryManager(), options.selectedDimensions());
    }
}
