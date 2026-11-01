package dev.kyoki.unbound.pager.mc.mixin;

import dev.kyoki.unbound.pager.mc.CanonicalSkyLight;
import net.minecraft.block.BlockState;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.chunk.WorldChunk;
import net.minecraft.world.chunk.ChunkSection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(WorldChunk.class)
public abstract class CanonicalSkyLightWorldChunkMixin {
    @Redirect(method = "setBlockState", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/chunk/ChunkSection;setBlockState(IIILnet/minecraft/block/BlockState;)Lnet/minecraft/block/BlockState;"))
    private BlockState unbound$changedLightInput(ChunkSection section, int x, int y, int z, BlockState state) {
        BlockState before = section.setBlockState(x, y, z, state);
        if (before != state) CanonicalSkyLight.geometryChanged((WorldChunk)(Object)this);
        return before;
    }
    @Inject(method = "<init>(Lnet/minecraft/server/world/ServerWorld;Lnet/minecraft/world/chunk/ProtoChunk;Lnet/minecraft/world/chunk/WorldChunk$EntityLoader;)V", at = @At("TAIL"))
    private void unbound$retainSkyAuthority(ServerWorld world, ProtoChunk source, WorldChunk.EntityLoader loader, CallbackInfo result) {
        CanonicalSkyLight.transfer(source, (WorldChunk)(Object)this);
    }
}
