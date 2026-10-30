package dev.kyoki.unbound.gameplay.mixin;

import dev.kyoki.unbound.gameplay.GameplayAnchors;
import dev.kyoki.unbound.gameplay.LogicalMap;
import dev.kyoki.unbound.spatial.GameplayPosition;
import dev.kyoki.unbound.spatial.LogicalMapGeometry;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.map.MapState;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(MapState.class)
public abstract class MapStateGameplayMixin implements LogicalMap {
    @Shadow @Final @Mutable public int centerX;
    @Shadow @Final @Mutable public int centerZ;
    @Unique private GameplayPosition unbound$logicalCenter;
    @Unique private boolean unbound$addressable = true;
    @Override public GameplayPosition unbound$center() { return unbound$logicalCenter; }
    @Override public void unbound$center(GameplayPosition center) { unbound$logicalCenter = center; ((MapState)(Object)this).markDirty(); }
    @Override public boolean unbound$active() { return unbound$addressable; }
    @Override public void unbound$project(int x, int z, boolean active) { centerX = x; centerZ = z; unbound$addressable = active; }

    @Inject(method = "writeNbt", at = @At("RETURN"))
    private void unbound$writeCenter(NbtCompound nbt, CallbackInfoReturnable<NbtCompound> ci) {
        if (unbound$logicalCenter != null) ci.getReturnValue().putByteArray("unbound_center", GameplayAnchors.encode(unbound$logicalCenter));
    }
    @Inject(method = "fromNbt", at = @At("RETURN"))
    private static void unbound$readCenter(NbtCompound nbt, CallbackInfoReturnable<MapState> ci) {
        if (nbt.contains("unbound_center", NbtElement.BYTE_ARRAY_TYPE)) ((LogicalMap)ci.getReturnValue()).unbound$center(GameplayAnchors.decode(nbt.getByteArray("unbound_center")));
    }
    @Inject(method = "copy", at = @At("RETURN"))
    private void unbound$copyCenter(CallbackInfoReturnable<MapState> ci) { ((LogicalMap)ci.getReturnValue()).unbound$center(unbound$logicalCenter); }
    @Inject(method = "zoomOut", at = @At("RETURN"))
    private void unbound$zoomCenter(int amount, CallbackInfoReturnable<MapState> ci) {
        if (unbound$logicalCenter == null) return;
        MapState zoomed = ci.getReturnValue();
        ((LogicalMap)zoomed).unbound$center(LogicalMapGeometry.recenter(unbound$logicalCenter, centerX, centerZ, zoomed.centerX, zoomed.centerZ));
    }
    @Inject(method = "update", at = @At("HEAD"), cancellable = true)
    private void unbound$localMarkers(PlayerEntity player, ItemStack stack, CallbackInfo ci) { if (!unbound$addressable) ci.cancel(); }
}
