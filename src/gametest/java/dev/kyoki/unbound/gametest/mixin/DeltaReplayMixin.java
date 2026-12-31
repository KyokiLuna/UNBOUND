package dev.kyoki.unbound.gametest.mixin;

import dev.kyoki.unbound.gametest.DeltaReplay;
import net.minecraft.block.BlockState;
import net.minecraft.world.chunk.Chunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "dev.kyoki.unbound.worldgen.NetherDeltas", remap = false)
abstract class DeltaReplayMixin {
    @Inject(method = "publish", at = @At("TAIL"))
    private static void unbound$published(Chunk chunk, int x, int y, int z, BlockState state, CallbackInfo ci) {
        DeltaReplay.record(chunk, x, y, z, state);
    }
}
