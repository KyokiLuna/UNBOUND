package dev.kyoki.unbound.pager.mc.mixin;

import dev.kyoki.unbound.pager.mc.CanonicalSkyBoundary;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.ChunkSerializer;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.poi.PointOfInterestStorage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ChunkSerializer.class)
public abstract class CanonicalSkyBoundarySerializerMixin {
    @Inject(method = "serialize", at = @At("RETURN"))
    private static void unbound$cachedBoundary(ServerWorld world, Chunk chunk, CallbackInfoReturnable<NbtCompound> cir) {
        CanonicalSkyBoundary.serialize(world, chunk, cir.getReturnValue());
    }
    @Inject(method = "deserialize", at = @At("RETURN"))
    private static void unbound$restoreBoundary(ServerWorld world, PointOfInterestStorage pois, ChunkPos pos, NbtCompound nbt,
            CallbackInfoReturnable<ProtoChunk> cir) {
        CanonicalSkyBoundary.restore(world, cir.getReturnValue(), nbt);
    }
}
