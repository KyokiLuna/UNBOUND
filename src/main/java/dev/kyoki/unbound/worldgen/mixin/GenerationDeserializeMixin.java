package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.GenerationContext;
import dev.kyoki.unbound.worldgen.GenerationStructureClone;
import dev.kyoki.unbound.worldgen.LogicalChunkGenerator;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.structure.StructureContext;
import net.minecraft.structure.StructureStart;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.ChunkSerializer;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.poi.PointOfInterestStorage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Capture logical identity before synchronous saved-chunk decoding reconstructs monument room geometry. */
@Mixin(ChunkSerializer.class)
public abstract class GenerationDeserializeMixin {
    @Inject(method = "deserialize", at = @At("HEAD"), cancellable = true)
    private static void unbound$capturedRead(ServerWorld world, PointOfInterestStorage poi, ChunkPos pos,
            NbtCompound nbt, CallbackInfoReturnable<ProtoChunk> cir) {
        GenerationContext active = GenerationContext.current();
        if (!(world.getChunkManager().getChunkGenerator() instanceof LogicalChunkGenerator generator)) {
            if (active != null) cir.setReturnValue(GenerationContext.raw(() -> ChunkSerializer.deserialize(world, poi, pos, nbt)));
            return;
        }
        if (active != null && active.generator() == generator) return;
        GenerationContext captured = generator.capture();
        cir.setReturnValue(captured.call(() -> ChunkSerializer.deserialize(world, poi, pos, nbt)));
    }

    @Redirect(method = "readStructureStarts", at = @At(value = "INVOKE", target = "Lnet/minecraft/structure/StructureStart;fromNbt(Lnet/minecraft/structure/StructureContext;Lnet/minecraft/nbt/NbtCompound;J)Lnet/minecraft/structure/StructureStart;"))
    private static StructureStart unbound$nativeRead(StructureContext registries, NbtCompound nbt, long seed) {
        return GenerationStructureClone.read(registries, nbt, seed);
    }
}
