package dev.kyoki.unbound.pager.mc.mixin;

import dev.kyoki.unbound.pager.mc.PristineTerrainChunk;
import dev.kyoki.unbound.worldgen.GenerationSerialization;
import dev.kyoki.unbound.worldgen.GenerationLightSerialization;
import dev.kyoki.unbound.worldgen.LogicalChunkGenerator;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.world.ChunkSerializer;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.WorldChunk;
import net.minecraft.world.chunk.WrapperProtoChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ChunkSerializer.class)
public abstract class PristineChunkSerializerMixin {
    @Inject(method = "serialize", at = @At("RETURN"))
    private static void unbound$approveExactSerialization(ServerWorld world, Chunk chunk, CallbackInfoReturnable<NbtCompound> cir) {
        boolean logical = world.getChunkManager().getChunkGenerator() instanceof LogicalChunkGenerator;
        GenerationSerialization.canonicalize(logical, cir.getReturnValue());
        GenerationLightSerialization.canonicalize(logical, world.getDimension().hasSkyLight(),
                world.getChunkManager().getLightingProvider(), chunk, cir.getReturnValue());
        WorldChunk full = chunk instanceof WorldChunk c ? c : chunk instanceof WrapperProtoChunk wrapper ? wrapper.getWrappedChunk() : null;
        if (full != null) PristineTerrainChunk.serialized(world, full, cir.getReturnValue());
    }
}
