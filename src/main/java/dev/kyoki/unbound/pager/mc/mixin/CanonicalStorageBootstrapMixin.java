package dev.kyoki.unbound.pager.mc.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import dev.kyoki.unbound.pager.mc.CanonicalStorageBootstrap;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.world.World;
import net.minecraft.world.dimension.DimensionOptions;
import net.minecraft.world.level.storage.LevelStorage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** World reads its registered dimension type in super(), before ServerWorld creates the chunk manager. */
@Mixin(ServerWorld.class)
public abstract class CanonicalStorageBootstrapMixin {
    @ModifyVariable(method = "<init>", at = @At("HEAD"), argsOnly = true, require = 1, expect = 1, allow = 1)
    private static DimensionOptions unbound$beforeWorld(DimensionOptions decoded, @Local(argsOnly = true) MinecraftServer server,
            @Local(argsOnly = true) LevelStorage.Session session, @Local(argsOnly = true) RegistryKey<World> dimension) {
        return CanonicalStorageBootstrap.beforeWorld(session.getWorldDirectory(dimension), dimension, decoded,
                server.getRegistryManager().get(RegistryKeys.DIMENSION_TYPE));
    }
}
