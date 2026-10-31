package dev.kyoki.unbound.pager.mc.mixin;

import dev.kyoki.unbound.frame.RebaseEngine;
import dev.kyoki.unbound.pager.mc.CanonicalTickMetadata;
import dev.kyoki.unbound.pager.mc.UnboundStorage;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.world.ChunkSerializer;
import net.minecraft.world.chunk.Chunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ChunkSerializer.class)
public abstract class CanonicalTickSerializerMixin {
    @Inject(method = "serialize", at = @At("RETURN"))
    private static void unbound$captureTickIdentity(ServerWorld world, Chunk chunk, CallbackInfoReturnable<NbtCompound> cir) {
        var directory = RebaseEngine.dimensionDir(world.getServer(), world.getRegistryKey());
        if (!UnboundStorage.canonicalSections(directory)) return;
        var frame = RebaseEngine.of(world.getServer()).frameOf(world).state();
        CanonicalTickMetadata.capture(chunk, cir.getReturnValue());
        try { cir.getReturnValue().putString(CanonicalTickMetadata.STORAGE_FRAME, frame.toJson(directory)); }
        catch (java.io.IOException failure) { throw new java.io.UncheckedIOException("Could not persist the immutable storage frame", failure); }
    }
}
