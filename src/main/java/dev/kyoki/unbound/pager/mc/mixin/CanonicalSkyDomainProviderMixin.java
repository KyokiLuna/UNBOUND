package dev.kyoki.unbound.pager.mc.mixin;

import dev.kyoki.unbound.pager.mc.CanonicalSkyDomain;
import dev.kyoki.unbound.pager.mc.CanonicalSkyBoundary;
import dev.kyoki.unbound.pager.mc.SkyIslandLight;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.ChunkSectionPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.chunk.ChunkNibbleArray;
import net.minecraft.world.chunk.ChunkProvider;
import net.minecraft.world.chunk.light.ChunkLightProvider;
import net.minecraft.world.chunk.light.ChunkSkyLightProvider;
import net.minecraft.world.chunk.light.SkyLightStorage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Bound vanilla's own source sweeps and propagation; BLOCK continues through its native provider. */
@Mixin(ChunkSkyLightProvider.class)
public abstract class CanonicalSkyDomainProviderMixin extends ChunkLightProvider<SkyLightStorage.Data, SkyLightStorage>
        implements CanonicalSkyDomain.Tracked {
    private CanonicalSkyDomainProviderMixin(ChunkProvider provider, SkyLightStorage storage) { super(provider, storage); }
    @Unique private volatile CanonicalSkyDomain.Domain unbound$domain;
    @Unique private int unbound$sourceY = Integer.MIN_VALUE;
    @Override public CanonicalSkyDomain.Domain unbound$skyDomain() { return unbound$domain; }
    @Override public void unbound$skyDomain(CanonicalSkyDomain.Domain domain) { unbound$domain = domain; }

    @Inject(method = "method_51529", at = @At("HEAD"), cancellable = true)
    private void unbound$darkChecks(long position, CallbackInfo ci) {
        if (!CanonicalSkyDomain.allowsBlock(this, position)) ci.cancel();
        else if (unbound$domain != null && unbound$domain.layered()) unbound$sourceY = BlockPos.unpackLongY(position);
    }
    @Inject(method = "method_51529", at = @At("RETURN"))
    private void unbound$leaveSourceGroup(long position, CallbackInfo ci) { unbound$sourceY = Integer.MIN_VALUE; }
    @Inject(method = "method_51585", at = @At("HEAD"), cancellable = true)
    private void unbound$layerCutoff(int x, int z, int missing, CallbackInfoReturnable<Integer> cir) {
        if (unbound$sourceY == Integer.MIN_VALUE || !unbound$domain.island(unbound$sourceY)) return;
        var owner = super.getChunk(x >> 4, z >> 4);
        cir.setReturnValue(SkyIslandLight.floor(owner == null ? null : owner.getChunkSkyLight(),
                unbound$domain, x & 15, unbound$sourceY, z & 15, missing));
    }
    @Inject(method = "propagateLight", at = @At("HEAD"), cancellable = true)
    private void unbound$layeredSources(ChunkPos pos, CallbackInfo ci) {
        if (SkyIslandLight.propagate(chunkProvider, lightStorage, this, unbound$domain, pos)) ci.cancel();
    }
    @Inject(method = "method_51531", at = @At("HEAD"), cancellable = true)
    private void unbound$darkIncreases(long position, long flags, int light, CallbackInfo ci) {
        if (!CanonicalSkyDomain.allowsBlock(this, position)) ci.cancel();
    }
    @Inject(method = "method_51530", at = @At("HEAD"), cancellable = true)
    private void unbound$darkDecreases(long position, long flags, CallbackInfo ci) {
        if (!CanonicalSkyDomain.allowsBlock(this, position)) ci.cancel();
    }
    @Inject(method = "method_51587", at = @At("HEAD"), cancellable = true)
    private void unbound$darkSparsePropagation(long position, Direction direction, int light, boolean increase, int below, CallbackInfo ci) {
        if (!CanonicalSkyDomain.allowsBlock(this, position)) ci.cancel();
    }
    @Redirect(method = "method_51531", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/chunk/light/SkyLightStorage;hasSection(J)Z"))
    private boolean unbound$skyIncrease(SkyLightStorage storage, long section, long position, long flags, int level) {
        return CanonicalSkyDomain.allowsSkyTransfer(unbound$domain, position, section) && storage.hasSection(section);
    }
    @Redirect(method = "method_51530", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/chunk/light/SkyLightStorage;hasSection(J)Z"))
    private boolean unbound$skyDecrease(SkyLightStorage storage, long section, long position, long flags) {
        return CanonicalSkyDomain.allowsSkyTransfer(unbound$domain, position, section) && storage.hasSection(section);
    }
    @Redirect(method = "method_51587", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/chunk/light/SkyLightStorage;hasSection(J)Z"))
    private boolean unbound$sparseSky(SkyLightStorage storage, long section, long position,
            Direction direction, int level, boolean increase, int below) {
        return CanonicalSkyDomain.allowsSkyTransfer(unbound$domain, position, section) && storage.hasSection(section);
    }
    @Redirect(method = "method_51586", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/chunk/light/SkyLightStorage;isAboveMinHeight(I)Z"))
    private boolean unbound$stopDownwardSweep(SkyLightStorage storage, int sectionY) {
        return (unbound$domain == null || unbound$domain.section(sectionY))
                && (unbound$sourceY == Integer.MIN_VALUE || !unbound$domain.island(unbound$sourceY)
                    || sectionY * 16 >= SkyIslandLight.groupBottom(unbound$sourceY))
                && storage.isAboveMinHeight(sectionY);
    }
    @Redirect(method = "method_51591", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/chunk/light/SkyLightStorage;isAtOrAboveTopmostSection(J)Z"))
    private boolean unbound$stopUpwardSweep(SkyLightStorage storage, long section) {
        return unbound$domain != null && (long)ChunkSectionPos.unpackY(section) * 16 >= unbound$domain.lightTop()
                || unbound$sourceY != Integer.MIN_VALUE && ChunkSectionPos.unpackY(section) * 16 >=
                        (unbound$domain.island(unbound$sourceY) ? SkyIslandLight.groupTop(unbound$sourceY) : unbound$domain.islandStart())
                || storage.isAtOrAboveTopmostSection(section);
    }
    @ModifyVariable(method = "method_51591", at = @At("HEAD"), argsOnly = true, ordinal = 3)
    private int unbound$startUpwardSweepInDomain(int nativeMinimum) {
        int minimum = unbound$domain == null ? nativeMinimum : Math.max(nativeMinimum, unbound$domain.lightBottom());
        return unbound$sourceY != Integer.MIN_VALUE && unbound$domain.island(unbound$sourceY)
                ? Math.max(minimum, SkyIslandLight.groupBottom(unbound$sourceY)) : minimum;
    }
    @Redirect(method = {"setColumnEnabled", "propagateLight"}, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/chunk/light/SkyLightStorage;method_51547(J)Lnet/minecraft/world/chunk/ChunkNibbleArray;"))
    private ChunkNibbleArray unbound$sourceRowsOnly(SkyLightStorage storage, long section) {
        return CanonicalSkyDomain.allowsSection(this, section)
                && (unbound$domain == null || !unbound$domain.island(ChunkSectionPos.unpackY(section) * 16))
                ? storage.method_51547(section) : null;
    }
    @Redirect(method = "method_51531", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/chunk/light/ChunkSkyLightProvider;getStateForLighting(Lnet/minecraft/util/math/BlockPos;)Lnet/minecraft/block/BlockState;"))
    private BlockState unbound$airSourceHalo(ChunkSkyLightProvider provider, BlockPos position) {
        return unbound$domain != null && !unbound$domain.geometry(position.getY()) ? Blocks.AIR.getDefaultState()
                : CanonicalSkyBoundary.state(super.getChunk(position.getX() >> 4, position.getZ() >> 4), position);
    }
}
