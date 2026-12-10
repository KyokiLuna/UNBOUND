package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.NativeNoiseCursor;
import net.minecraft.block.BlockState;
import net.minecraft.world.gen.chunk.ChunkNoiseSampler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(ChunkNoiseSampler.class)
public abstract class NativeNoiseCursorMixin implements NativeNoiseCursor.Sampler {
    @Override @Invoker("sampleBlockState")
    public abstract BlockState unbound$sampleNativeBlock();
    @Override @Invoker("getHorizontalCellBlockCount")
    public abstract int unbound$nativeCellWidth();

    @Override @Invoker("getVerticalCellBlockCount")
    public abstract int unbound$nativeCellHeight();


    @ModifyArg(method = "sampleStartDensity", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/world/gen/chunk/ChunkNoiseSampler;sampleDensity(ZI)V"),
            index = 1, require = 1, expect = 1, allow = 1)
    private int unbound$sourcePlane(int firstNativeCell) {
        return NativeNoiseCursor.firstDensityColumn((ChunkNoiseSampler) (Object) this, firstNativeCell);
    }
}
