package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.PaletteMetadata;
import net.minecraft.util.collection.PaletteStorage;
import net.minecraft.world.chunk.PalettedContainer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** One construction boundary for generation, resize, copies, packets and saves. */
@Mixin(PalettedContainer.Data.class)
public abstract class PaletteMetadataMixin {
    @ModifyVariable(method = "<init>", at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private static PalettedContainer.DataProvider<?> unbound$localDescriptor(PalettedContainer.DataProvider<?> config) {
        return PaletteMetadata.configuration(config);
    }

    @ModifyVariable(method = "<init>", at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private static PaletteStorage unbound$emptyIndices(PaletteStorage storage) {
        return PaletteMetadata.storage(storage);
    }
}
