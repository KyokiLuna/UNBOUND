package dev.kyoki.unbound.gameplay.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import dev.kyoki.unbound.gameplay.LogicalWorldSpawn;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.world.ChunkTicketType;
import net.minecraft.server.world.ServerChunkManager;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.level.ServerWorldProperties;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MinecraftServer.class)
abstract class PrimarySpawnGameplayMixin {
    @Inject(method = "setupSpawn", at = @At("RETURN"))
    private static void unbound$initialSpawn(ServerWorld world, ServerWorldProperties properties,
            boolean bonusChest, boolean debug, CallbackInfo ci) {
        LogicalWorldSpawn.initialized(world);
    }

    @WrapOperation(method = "prepareStartRegion", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/world/ServerChunkManager;addTicket(Lnet/minecraft/server/world/ChunkTicketType;Lnet/minecraft/util/math/ChunkPos;ILjava/lang/Object;)V"),
            require = 1, allow = 1)
    private <T> void unbound$startTicket(ServerChunkManager manager, ChunkTicketType<T> type, ChunkPos pos, int radius,
            T key, Operation<Void> original, @Share("unbound$release") LocalRef<Runnable> release) {
        original.call(manager, type, pos, radius, key);
        release.set(LogicalWorldSpawn.releaseAfterPreparation(((MinecraftServer)(Object)this).getOverworld(),
                manager, type, pos, radius, key));
    }

    @Inject(method = "prepareStartRegion", at = @At("RETURN"))
    private void unbound$prepared(CallbackInfo ci, @Share("unbound$release") LocalRef<Runnable> release) {
        if (release.get() != null) release.get().run();
    }
}
