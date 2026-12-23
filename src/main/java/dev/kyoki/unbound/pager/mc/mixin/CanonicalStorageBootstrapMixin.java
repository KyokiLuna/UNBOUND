package dev.kyoki.unbound.pager.mc.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.kyoki.unbound.pager.mc.CanonicalStorageBootstrap;
import net.minecraft.registry.RegistryKey;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.world.World;
import net.minecraft.world.dimension.DimensionOptions;
import net.minecraft.world.gen.chunk.ChunkGenerator;
import net.minecraft.world.level.storage.LevelStorage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Choose the actual runtime generator before entity storage, without rewriting saved DimensionOptions. */
@Mixin(ServerWorld.class)
public abstract class CanonicalStorageBootstrapMixin {
    @ModifyExpressionValue(method = "<init>", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/dimension/DimensionOptions;chunkGenerator()Lnet/minecraft/world/gen/chunk/ChunkGenerator;"),
            require = 1, expect = 1, allow = 1)
    private ChunkGenerator unbound$beforeIo(ChunkGenerator decoded, @Local(argsOnly = true) LevelStorage.Session session,
            @Local(argsOnly = true) RegistryKey<World> dimension, @Local(argsOnly = true) DimensionOptions options) {
        return CanonicalStorageBootstrap.beforeEntityStorage(session, dimension,
                new DimensionOptions(options.dimensionTypeEntry(), decoded));
    }
}
