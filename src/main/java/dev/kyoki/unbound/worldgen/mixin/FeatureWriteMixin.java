package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.GenerationWrites;
import net.minecraft.block.BlockState;
import net.minecraft.world.chunk.ChunkSection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Includes direct native ore writes as well as ordinary ChunkRegion placement. */
@Mixin(ChunkSection.class)
public abstract class FeatureWriteMixin implements GenerationWrites.Section {
    @Unique private boolean unbound$featureWrites;

    @Override public void unbound$enableFeatureWrites() { unbound$featureWrites = true; }
    @Override public boolean unbound$hasFeatureWrites() { return unbound$featureWrites; }

    @Inject(method = "setBlockState(IIILnet/minecraft/block/BlockState;Z)Lnet/minecraft/block/BlockState;", at = @At("HEAD"))
    private void unbound$record(int x, int y, int z, BlockState state, boolean lock, CallbackInfoReturnable<BlockState> cir) {
        if (unbound$featureWrites) GenerationWrites.record((ChunkSection)(Object)this, x, y, z, state);
    }
}
