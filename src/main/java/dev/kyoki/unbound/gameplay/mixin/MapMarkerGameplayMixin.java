package dev.kyoki.unbound.gameplay.mixin;

import dev.kyoki.unbound.gameplay.LogicalMapMarkers;
import java.util.Map;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.map.MapBannerMarker;
import net.minecraft.item.map.MapFrameMarker;
import net.minecraft.item.map.MapIcon;
import net.minecraft.item.map.MapState;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.BlockView;
import net.minecraft.world.WorldAccess;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Native owner hooks; exact marker ownership and projection live in LogicalMapMarkers. */
@Mixin(MapState.class)
public abstract class MapMarkerGameplayMixin implements LogicalMapMarkers.Access {
    @Shadow @Final private Map<String, MapBannerMarker> banners;
    @Shadow @Final private Map<String, MapFrameMarker> frames;
    @Shadow @Final private Map<String, MapIcon> icons;
    @Shadow private int iconCount;
    @Unique private final LogicalMapMarkers.State unbound$markers = new LogicalMapMarkers.State();
    @Override public LogicalMapMarkers.State unbound$markers() { return unbound$markers; }
    @Override public Map<String, MapBannerMarker> unbound$banners() { return banners; }
    @Override public Map<String, MapFrameMarker> unbound$frames() { return frames; }
    @Override public Map<String, MapIcon> unbound$icons() { return icons; }
    @Override public void unbound$refreshMarkerIconCount() { iconCount = (int)icons.values().stream().filter(icon -> icon.getType().shouldUseIconCountLimit()).count(); }

    @Inject(method = "fromNbt", at = @At("RETURN"))
    private static void unbound$loadMarkers(NbtCompound nbt, CallbackInfoReturnable<MapState> ci) { LogicalMapMarkers.read(ci.getReturnValue(), nbt); }
    @Inject(method = "writeNbt", at = @At("HEAD"))
    private void unbound$prepareSavedChart(NbtCompound nbt, CallbackInfoReturnable<NbtCompound> ci) { LogicalMapMarkers.beforeMutation((MapState)(Object)this); }
    @Inject(method = "writeNbt", at = @At("RETURN"))
    private void unbound$saveMarkers(NbtCompound nbt, CallbackInfoReturnable<NbtCompound> ci) { LogicalMapMarkers.write((MapState)(Object)this, ci.getReturnValue()); }
    @Inject(method = "copy", at = @At("RETURN"))
    private void unbound$copyMarkers(CallbackInfoReturnable<MapState> ci) { LogicalMapMarkers.copy((MapState)(Object)this, ci.getReturnValue()); }

    @Inject(method = "update", at = @At("HEAD"), cancellable = true)
    private void unbound$beforeUpdate(PlayerEntity player, ItemStack stack, CallbackInfo ci) { if (!LogicalMapMarkers.beforeMutation((MapState)(Object)this)) ci.cancel(); }
    @Inject(method = "update", at = @At("RETURN"))
    private void unbound$afterUpdate(PlayerEntity player, ItemStack stack, CallbackInfo ci) { LogicalMapMarkers.afterMutation((MapState)(Object)this); }
    @Inject(method = "addBanner", at = @At("HEAD"), cancellable = true)
    private void unbound$beforeBanner(WorldAccess world, BlockPos pos, CallbackInfoReturnable<Boolean> ci) { if (!LogicalMapMarkers.beforeMutation((MapState)(Object)this)) ci.setReturnValue(false); }
    @Inject(method = "addBanner", at = @At("RETURN"))
    private void unbound$afterBanner(WorldAccess world, BlockPos pos, CallbackInfoReturnable<Boolean> ci) { LogicalMapMarkers.afterMutation((MapState)(Object)this); }
    @Inject(method = "removeBanner", at = @At("HEAD"), cancellable = true)
    private void unbound$beforeBannerRemoval(BlockView world, int x, int z, CallbackInfo ci) { if (!LogicalMapMarkers.beforeMutation((MapState)(Object)this)) ci.cancel(); }
    @Inject(method = "removeBanner", at = @At("RETURN"))
    private void unbound$afterBannerRemoval(BlockView world, int x, int z, CallbackInfo ci) { LogicalMapMarkers.afterMutation((MapState)(Object)this); }
    @Inject(method = "removeFrame", at = @At("HEAD"), cancellable = true)
    private void unbound$beforeFrameRemoval(BlockPos pos, int id, CallbackInfo ci) { if (!LogicalMapMarkers.beforeMutation((MapState)(Object)this)) ci.cancel(); }
    @Inject(method = "removeFrame", at = @At("RETURN"))
    private void unbound$afterFrameRemoval(BlockPos pos, int id, CallbackInfo ci) { LogicalMapMarkers.afterMutation((MapState)(Object)this); }
}
