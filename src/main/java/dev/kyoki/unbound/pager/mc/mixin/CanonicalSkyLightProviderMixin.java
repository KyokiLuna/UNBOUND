package dev.kyoki.unbound.pager.mc.mixin;

import dev.kyoki.unbound.pager.mc.CanonicalSkyLight;
import java.util.function.Supplier;
import net.minecraft.server.world.ServerLightingProvider;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Util;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.chunk.ChunkProvider;
import net.minecraft.world.chunk.light.LightingProvider;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(ServerLightingProvider.class)
public abstract class CanonicalSkyLightProviderMixin extends LightingProvider implements CanonicalSkyLight.GuardTracked {
    private CanonicalSkyLightProviderMixin(ChunkProvider provider, boolean blocks, boolean sky) { super(provider, blocks, sky); }
    @Unique private final CanonicalSkyLight.Guards unbound$skyGuards = new CanonicalSkyLight.Guards();
    @Override public CanonicalSkyLight.Guards unbound$skyGuards() { return unbound$skyGuards; }
    @Override public ServerWorld unbound$skyWorld() { return world instanceof ServerWorld server ? server : null; }
    @Redirect(method = "updateChunkStatus", at = @At(value = "INVOKE", target = "Lnet/minecraft/util/Util;debugRunnable(Ljava/lang/Runnable;Ljava/util/function/Supplier;)Ljava/lang/Runnable;"))
    private Runnable unbound$retireExtraGuard(Runnable nativeTask, Supplier<String> name, ChunkPos position) {
        return Util.debugRunnable(() -> {
            dev.kyoki.unbound.worldgen.GenerationLightBatch.flush((LightingProvider)(Object)this);
            nativeTask.run();
            CanonicalSkyLight.unloaded((LightingProvider)(Object)this, position);
        }, name);
    }
}
