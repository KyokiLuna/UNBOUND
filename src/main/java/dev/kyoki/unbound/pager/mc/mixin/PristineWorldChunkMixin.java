package dev.kyoki.unbound.pager.mc.mixin;

import dev.kyoki.unbound.pager.mc.PristineTerrainChunk;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.chunk.WorldChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(WorldChunk.class)
public abstract class PristineWorldChunkMixin implements PristineTerrainChunk.TrackedChunk {
    @Unique private PristineTerrainChunk.Candidate unbound$baseline;

    @Override public PristineTerrainChunk.Candidate unbound$pristineBaseline() { return unbound$baseline; }
    @Override public void unbound$pristineBaseline(PristineTerrainChunk.Candidate candidate) { unbound$baseline = candidate; }

    @Inject(method = "<init>(Lnet/minecraft/server/world/ServerWorld;Lnet/minecraft/world/chunk/ProtoChunk;Lnet/minecraft/world/chunk/WorldChunk$EntityLoader;)V", at = @At("TAIL"))
    private void unbound$freshBaseline(ServerWorld world, ProtoChunk proto, WorldChunk.EntityLoader loader, CallbackInfo ci) {
        unbound$baseline = PristineTerrainChunk.fresh(world, (WorldChunk) (Object) this, proto);
    }
}
