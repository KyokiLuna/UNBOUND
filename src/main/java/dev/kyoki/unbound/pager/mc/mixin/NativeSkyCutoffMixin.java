package dev.kyoki.unbound.pager.mc.mixin;

import dev.kyoki.unbound.pager.mc.NativeSkyCutoff;
import dev.kyoki.unbound.pager.mc.CanonicalSkyDomain;
import dev.kyoki.unbound.pager.mc.CanonicalSkyBoundary;
import dev.kyoki.unbound.pager.mc.SkyIslandLight;
import net.minecraft.world.BlockView;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.light.ChunkSkyLight;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ChunkSkyLight.class)
public abstract class NativeSkyCutoffMixin implements NativeSkyCutoff.Tracked, SkyIslandLight.Tracked {
    @Unique private int[] unbound$floors;
    @Unique private volatile CanonicalSkyDomain.Domain unbound$domain;
    @Unique private volatile SkyIslandLight.Profile unbound$islands;
    @Unique private volatile int[] unbound$outsideIsland;
    @Override public int[] unbound$externalSkyFloors() { return unbound$floors; }
    @Override public void unbound$externalSkyFloors(int[] values) { unbound$floors = values; }
    @Override public CanonicalSkyDomain.Domain unbound$skyDomain() { return unbound$domain; }
    @Override public void unbound$skyDomain(CanonicalSkyDomain.Domain domain) { unbound$domain = domain; }
    @Override public SkyIslandLight.Profile unbound$islandSky() { return unbound$islands; }
    @Override public void unbound$islandSky(SkyIslandLight.Profile profile) { unbound$islands = profile; }
    @Override public int[] unbound$excludedIslandRoof() { return unbound$outsideIsland; }
    @Override public void unbound$excludedIslandRoof(int[] roof) { unbound$outsideIsland = roof; }
    @Inject(method = "refreshSurfaceY", at = @At("HEAD"), cancellable = true)
    private void unbound$refreshSourceDomain(Chunk chunk, CallbackInfo ci) {
        if (unbound$domain == null && CanonicalSkyBoundary.attached(chunk) == null) return;
        CanonicalSkyDomain.refresh((ChunkSkyLight)(Object)this, chunk, unbound$domain); ci.cancel();
    }
    @Inject(method = "refreshSurfaceY", at = @At("RETURN"))
    private void unbound$retainExcludedRoof(Chunk chunk, CallbackInfo ci) { NativeSkyCutoff.apply((ChunkSkyLight)(Object)this); }
    @Inject(method = "isSkyLightAccessible(Lnet/minecraft/world/BlockView;III)Z", at = @At("HEAD"), cancellable = true)
    private void unbound$unchangedExcludedRoof(BlockView view, int x, int y, int z, CallbackInfoReturnable<Boolean> cir) {
        if (unbound$domain != null && unbound$domain.island(y)) {
            cir.setReturnValue(SkyIslandLight.update((ChunkSkyLight)(Object)this, view, x, y, z));
            return;
        }
        if (unbound$domain != null && !unbound$domain.light(y) || NativeSkyCutoff.excludes((ChunkSkyLight)(Object)this, x, y, z)) cir.setReturnValue(false);
    }
    @ModifyVariable(method = "isSkyLightAccessible(Lnet/minecraft/world/BlockView;III)Z", at = @At("HEAD"), argsOnly = true)
    private BlockView unbound$sourceGeometry(BlockView view) { return CanonicalSkyBoundary.geometry(view, unbound$domain); }
}
