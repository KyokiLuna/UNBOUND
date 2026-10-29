package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.GenerationContext;
import net.minecraft.util.math.random.Random;
import net.minecraft.util.math.random.RandomSplitter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Aquifer split coordinates are 16x12x16 cells, unlike the block coordinates used by ore/surface splitters. */
@Mixin(targets = "net.minecraft.world.gen.chunk.AquiferSampler$Impl")
public abstract class AquiferSeedMixin {
    @Redirect(method = "apply", at = @At(value = "INVOKE", target = "Lnet/minecraft/util/math/random/RandomSplitter;split(III)Lnet/minecraft/util/math/random/Random;"))
    private Random unbound$logicalAquiferCell(RandomSplitter splitter, int x, int y, int z) {
        GenerationContext context = GenerationContext.current();
        if (context == null) return splitter.split(x, y, z);
        return Random.create(context.seed(context.worldSeed(), 0x41515549464552L, Math.multiplyExact(x, 16), Math.multiplyExact(y, 12), Math.multiplyExact(z, 16)));
    }
}
