package dev.kyoki.unbound.pager.mc.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.kyoki.unbound.frame.RebaseEngine;
import dev.kyoki.unbound.pager.mc.CanonicalTickMetadata;
import dev.kyoki.unbound.pager.mc.UnboundStorage;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.world.ChunkSerializer;
import net.minecraft.world.chunk.Chunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Run after the existing priority-1000 serializer hooks; never cancel or bypass their return injections. */
@Mixin(value = ChunkSerializer.class, priority = 900)
public abstract class CanonicalTickSerializerMixin {
    @ModifyReturnValue(method = "serialize", at = @At("RETURN"))
    private static NbtCompound unbound$captureTickIdentity(NbtCompound result, ServerWorld world, Chunk chunk) {
        var directory = RebaseEngine.dimensionDir(world.getServer(), world.getRegistryKey());
        if (!UnboundStorage.canonicalSections(directory)) {
            if (RebaseEngine.isUnbound(world)) CanonicalTickMetadata.capture(chunk, result, false);
            return result;
        }
        var frame = RebaseEngine.of(world.getServer()).frameOf(world).state();
        CanonicalTickMetadata.capture(chunk, result, true);
        try {
            result.putString(CanonicalTickMetadata.STORAGE_FRAME, frame.toJson(directory));
            return dev.kyoki.unbound.pager.mc.CanonicalIngressStamp.capture(result, frame);
        } catch (java.io.IOException failure) {
            throw new java.io.UncheckedIOException("Could not persist the immutable storage frame", failure);
        }
    }
}
