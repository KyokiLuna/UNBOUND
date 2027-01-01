package dev.kyoki.unbound.pager.mc.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.DynamicOps;
import dev.kyoki.unbound.pager.mc.PristineTerrainChunk;
import dev.kyoki.unbound.worldgen.GenerationSerialization;
import dev.kyoki.unbound.worldgen.GenerationLightSerialization;
import dev.kyoki.unbound.worldgen.LogicalChunkGenerator;
import dev.kyoki.unbound.worldgen.GenerationContext;
import dev.kyoki.unbound.worldgen.GenerationStructureClone;
import dev.kyoki.unbound.worldgen.SectionPaletteNbt;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.structure.StructureContext;
import net.minecraft.structure.StructureStart;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.ChunkSerializer;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ChunkNibbleArray;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.chunk.WorldChunk;
import net.minecraft.world.chunk.WrapperProtoChunk;
import net.minecraft.world.poi.PointOfInterestStorage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.Slice;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ChunkSerializer.class)
public abstract class PristineChunkSerializerMixin {
    /** Saved structure reconstruction uses the same captured logical identity as fresh generation. */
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

    @WrapOperation(method = "serialize", slice = @Slice(from = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/chunk/ChunkSection;getBlockStateContainer()Lnet/minecraft/world/chunk/PalettedContainer;")),
            at = @At(value = "INVOKE", remap = false,
                    target = "Lcom/mojang/serialization/Codec;encodeStart(Lcom/mojang/serialization/DynamicOps;Ljava/lang/Object;)Lcom/mojang/serialization/DataResult;"),
            require = 2, allow = 2)
    private static DataResult<NbtElement> unbound$sectionPalette(Codec<?> codec, DynamicOps<NbtElement> ops,
            Object input, Operation<DataResult<NbtElement>> original,
            @Share("unbound$palettes") LocalRef<SectionPaletteNbt> palettes) {
        if (palettes.get() == null) palettes.set(new SectionPaletteNbt());
        return palettes.get().encode(codec, ops, input, original);
    }

    // The first compound is the chunk root. The second is the current section.
    @WrapOperation(method = "serialize", at = @At(value = "INVOKE", ordinal = 0,
            target = "Lnet/minecraft/world/chunk/ChunkNibbleArray;isUninitialized()Z"), require = 1)
    private static boolean unbound$writeBlockLight(ChunkNibbleArray layer, Operation<Boolean> omitted,
            @Local(ordinal = 1) NbtCompound section) {
        return omitted.call(layer) || GenerationLightSerialization.writeUniform(section, "BlockLight", layer);
    }

    @WrapOperation(method = "serialize", at = @At(value = "INVOKE", ordinal = 1,
            target = "Lnet/minecraft/world/chunk/ChunkNibbleArray;isUninitialized()Z"), require = 1)
    private static boolean unbound$writeSkyLight(ChunkNibbleArray layer, Operation<Boolean> omitted,
            @Local(ordinal = 1) NbtCompound section) {
        return omitted.call(layer) || GenerationLightSerialization.writeUniform(section, "SkyLight", layer);
    }

    @Inject(method = "serialize", at = @At("RETURN"))
    private static void unbound$approveExactSerialization(ServerWorld world, Chunk chunk, CallbackInfoReturnable<NbtCompound> cir) {
        boolean logical = world.getChunkManager().getChunkGenerator() instanceof LogicalChunkGenerator;
        GenerationSerialization.canonicalize(logical, cir.getReturnValue());
        GenerationLightSerialization.canonicalize(logical, world.getDimension().hasSkyLight(),
                world.getChunkManager().getLightingProvider(), chunk, cir.getReturnValue());
        WorldChunk full = chunk instanceof WorldChunk c ? c : chunk instanceof WrapperProtoChunk wrapper ? wrapper.getWrappedChunk() : null;
        if (full != null) {
            dev.kyoki.unbound.simulation.SimulationCatchUp.serialized(world, full, cir.getReturnValue());
            PristineTerrainChunk.serialized(world, full, cir.getReturnValue());
        }
    }
    @Inject(method = "deserialize", at = @At("RETURN"))
    private static void unbound$restoreSimulationClock(ServerWorld world, PointOfInterestStorage poi, ChunkPos pos,
            NbtCompound nbt, CallbackInfoReturnable<ProtoChunk> cir) {
        if (cir.getReturnValue() instanceof WrapperProtoChunk wrapper)
            dev.kyoki.unbound.simulation.SimulationCatchUp.restored(world, wrapper.getWrappedChunk(), nbt);
    }

}
