package dev.kyoki.unbound.gameplay.mixin;

import dev.kyoki.unbound.gameplay.GameplayAnchors;
import dev.kyoki.unbound.gameplay.DeferredGameplayAddress;
import dev.kyoki.unbound.gameplay.LogicalMap;
import dev.kyoki.unbound.gameplay.MapAltitude;
import dev.kyoki.unbound.gameplay.LogicalMaps;
import dev.kyoki.unbound.spatial.GameplayPosition;
import dev.kyoki.unbound.spatial.LogicalMapGeometry;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.map.MapState;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.server.MinecraftServer;
import net.minecraft.registry.RegistryKey;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(MapState.class)
public abstract class MapStateGameplayMixin implements LogicalMap {
    @Shadow @Final @Mutable public int centerX;
    @Shadow @Final @Mutable public int centerZ;
    @Unique private final DeferredGameplayAddress unbound$center=new DeferredGameplayAddress();
    @Unique private final MapAltitude unbound$altitude = new MapAltitude();
    @Override public MapAltitude unbound$altitude() { return unbound$altitude; }
    @Unique private boolean unbound$addressable = true;
    @Override public GameplayPosition unbound$center() { return unbound$center.value(); }
    @Override public void unbound$center(GameplayPosition center) {unbound$center.value(center);((MapState)(Object)this).markDirty();}
    @Override public MinecraftServer unbound$owner(){return unbound$center.owner();}
    @Override public void unbound$owner(MinecraftServer server){unbound$center.owner(server);}
    @Override public byte[] unbound$storedCenter(){return unbound$center.stored();}
    @Override public void unbound$storedCenter(byte[] descriptor){unbound$center.load(descriptor);}
    @Override public boolean unbound$active() { return unbound$addressable; }
    @Override public void unbound$project(int x, int z, boolean active) { centerX = x; centerZ = z; unbound$addressable = active; }

    @Inject(method = "writeNbt", at = @At("RETURN"))
    private void unbound$writeCenter(NbtCompound nbt, CallbackInfoReturnable<NbtCompound> ci) {
        unbound$altitude.write(ci.getReturnValue());
        byte[] stored=unbound$center.save();if(stored!=null)ci.getReturnValue().putByteArray("unbound_center",stored);
    }
    @Inject(method = "fromNbt", at = @At("RETURN"))
    private static void unbound$readCenter(NbtCompound nbt, CallbackInfoReturnable<MapState> ci) {
        ((LogicalMap)ci.getReturnValue()).unbound$altitude().read(nbt);
        if (nbt.contains("unbound_center", NbtElement.BYTE_ARRAY_TYPE)) ((LogicalMap)ci.getReturnValue()).unbound$storedCenter(nbt.getByteArray("unbound_center"));
    }
    @Inject(method = "copy", at = @At("RETURN"))
    private void unbound$copyCenter(CallbackInfoReturnable<MapState> ci) {
        ((LogicalMap)ci.getReturnValue()).unbound$altitude().inherit(unbound$altitude);
        LogicalMap copy=(LogicalMap)ci.getReturnValue();copy.unbound$owner(unbound$center.owner());
        byte[] stored=unbound$center.stored();if(stored!=null)copy.unbound$storedCenter(stored);else copy.unbound$center(unbound$center.value());
    }
    @Inject(method = "zoomOut", at = @At("RETURN"))
    private void unbound$zoomCenter(int amount, CallbackInfoReturnable<MapState> ci) {
        ((LogicalMap)ci.getReturnValue()).unbound$altitude().inherit(unbound$altitude);
        GameplayPosition center=unbound$center.value();if(center==null)return;
        MapState zoomed = ci.getReturnValue();
        ((LogicalMap)zoomed).unbound$owner(unbound$center.owner());
        ((LogicalMap)zoomed).unbound$center(LogicalMapGeometry.recenter(center,centerX,centerZ,zoomed.centerX,zoomed.centerZ));
    }
    @Inject(method = "update", at = @At("HEAD"), cancellable = true)
    private void unbound$localMarkers(PlayerEntity player, ItemStack stack, CallbackInfo ci) { if (!unbound$addressable) ci.cancel(); }

    @Redirect(method = "addIcon", at = @At(value = "FIELD", target = "Lnet/minecraft/item/map/MapState;dimension:Lnet/minecraft/registry/RegistryKey;"))
    private RegistryKey<World> unbound$netherIconRotation(MapState map) { return LogicalMaps.iconDimension(map.dimension); }
}
