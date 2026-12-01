package dev.kyoki.unbound.worldgen.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.kyoki.unbound.worldgen.GenerationPaletteAccess;
import net.minecraft.block.BlockState;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.PalettedContainer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ChunkSection.class)
public abstract class LocalPaletteCountsMixin {
    @WrapOperation(method = "calculateCounts", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/chunk/PalettedContainer;count(Lnet/minecraft/world/chunk/PalettedContainer$Counter;)V"))
    private void unbound$countLocalPalette(PalettedContainer<BlockState> blocks, PalettedContainer.Counter<BlockState> counter,
            Operation<Void> original) {
        if (blocks.getClass() != PalettedContainer.class
                || !((GenerationPaletteAccess<BlockState>)blocks).unbound$countLocal(counter)) original.call(blocks, counter);
    }
}
