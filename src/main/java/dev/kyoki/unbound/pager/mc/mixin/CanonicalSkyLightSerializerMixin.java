package dev.kyoki.unbound.pager.mc.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.kyoki.unbound.pager.mc.CanonicalSkyLight;
import dev.kyoki.unbound.worldgen.GenerationLightSerialization;
import dev.kyoki.unbound.worldgen.LogicalChunkGenerator;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.ChunkSectionPos;
import net.minecraft.world.ChunkSerializer;
import net.minecraft.world.LightType;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ChunkNibbleArray;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.chunk.light.LightingProvider;
import net.minecraft.world.poi.PointOfInterestStorage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ChunkSerializer.class)
public abstract class CanonicalSkyLightSerializerMixin {
    @WrapOperation(method = "deserialize", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/chunk/light/LightingProvider;enqueueSectionData(Lnet/minecraft/world/LightType;Lnet/minecraft/util/math/ChunkSectionPos;Lnet/minecraft/world/chunk/ChunkNibbleArray;)V"),
            require = 2, expect = 2, allow = 2)
    private static void unbound$compactUniformImport(LightingProvider lighting, LightType type, ChunkSectionPos pos,
            ChunkNibbleArray data, Operation<Void> enqueue, @Local(argsOnly = true) ServerWorld world) {
        enqueue.call(lighting, type, pos, world.getChunkManager().getChunkGenerator() instanceof LogicalChunkGenerator
                ? GenerationLightSerialization.compactImported(data) : data);
    }

    @Inject(method = "serialize", at = @At("RETURN"))
    private static void unbound$cacheSkyAuthority(ServerWorld world, Chunk chunk, CallbackInfoReturnable<NbtCompound> result) {
        CanonicalSkyLight.serialize(world, chunk, result.getReturnValue());
    }
    @Inject(method = "deserialize", at = @At("RETURN"))
    private static void unbound$restoreSkyAuthority(ServerWorld world, PointOfInterestStorage pois, ChunkPos pos, NbtCompound nbt,
            CallbackInfoReturnable<ProtoChunk> result) {
        CanonicalSkyLight.restore(world, result.getReturnValue(), nbt);
    }
}
