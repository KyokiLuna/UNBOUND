package dev.kyoki.unbound.pager.mc.mixin;

import com.mojang.datafixers.util.Either;
import dev.kyoki.unbound.pager.mc.CanonicalSkyDomain;
import java.util.concurrent.CompletableFuture;
import net.minecraft.server.world.ChunkHolder;
import net.minecraft.server.world.ServerLightingProvider;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ChunkStatus;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Establish the physical source policy before native refresh and before a saved LIGHT replay. */
@Mixin(ChunkStatus.class)
public abstract class CanonicalSkyDomainStatusMixin {
    @Inject(method = "getInitializeLightingFuture", at = @At("HEAD"))
    private static void unbound$beforeNativeSurface(ServerLightingProvider lighting, Chunk chunk,
            CallbackInfoReturnable<CompletableFuture<Either<Chunk, ChunkHolder.Unloaded>>> ci) {
        CanonicalSkyDomain.configure(lighting, chunk);
    }
    @Inject(method = "getLightingFuture", at = @At("HEAD"))
    private static void unbound$beforeLightReplay(ServerLightingProvider lighting, Chunk chunk,
            CallbackInfoReturnable<CompletableFuture<Either<Chunk, ChunkHolder.Unloaded>>> ci) {
        if (CanonicalSkyDomain.configure(lighting, chunk)) chunk.refreshSurfaceY();
    }
}
