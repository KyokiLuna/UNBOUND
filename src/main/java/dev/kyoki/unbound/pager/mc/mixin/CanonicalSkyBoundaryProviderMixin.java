package dev.kyoki.unbound.pager.mc.mixin;

import dev.kyoki.unbound.pager.mc.CanonicalSkyBoundary;
import dev.kyoki.unbound.pager.mc.CanonicalSkyDomain;
import net.minecraft.world.BlockView;
import net.minecraft.world.chunk.ChunkProvider;
import net.minecraft.world.chunk.light.ChunkLightProvider;
import net.minecraft.world.chunk.light.ChunkSkyLightProvider;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Dynamic SKY opacity and face queries use the same prepared geometry as native state lookup. */
@Mixin(ChunkLightProvider.class)
public abstract class CanonicalSkyBoundaryProviderMixin {
    @Unique private BlockView unbound$skyGeometry;

    @Redirect(method = {"getOpacity", "getOpaqueShape(Lnet/minecraft/block/BlockState;JLnet/minecraft/util/math/Direction;)Lnet/minecraft/util/shape/VoxelShape;"},
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/chunk/ChunkProvider;getWorld()Lnet/minecraft/world/BlockView;"))
    private BlockView unbound$preparedSkyGeometry(ChunkProvider provider) {
        if (!((Object)this instanceof ChunkSkyLightProvider)) return provider.getWorld();
        if (unbound$skyGeometry == null) unbound$skyGeometry = CanonicalSkyBoundary.view(provider, () -> CanonicalSkyDomain.of(this));
        return unbound$skyGeometry;
    }
}
