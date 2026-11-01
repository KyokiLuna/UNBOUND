package dev.kyoki.unbound.pager.mc.mixin;

import dev.kyoki.unbound.pager.mc.CanonicalBeacon;
import java.util.List;
import net.minecraft.block.BlockState;
import net.minecraft.block.entity.BeaconBlockEntity;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.block.entity.BlockEntityType;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Native local scan/colors/base/effect timing remain native; exterior authority gates the completed beam. */
@Mixin(BeaconBlockEntity.class)
public abstract class CanonicalBeaconMixin extends BlockEntity implements CanonicalBeacon.Tracked {
    @Shadow private List<BeaconBlockEntity.BeamSegment> beamSegments;
    @Unique private final CanonicalBeacon.State unbound$beacon = new CanonicalBeacon.State();
    protected CanonicalBeaconMixin(BlockEntityType<?> type, BlockPos pos, BlockState state) { super(type, pos, state); }
    @Override public CanonicalBeacon.State unbound$beacon() { return unbound$beacon; }

    @Inject(method = "tick", at = @At("HEAD"))
    private static void unbound$exterior(World world, BlockPos pos, BlockState state, BeaconBlockEntity beacon, CallbackInfo ci) {
        if (world instanceof ServerWorld server) ((CanonicalBeacon.Tracked)beacon).unbound$beacon().tick(server, beacon);
    }
    @Redirect(method = "tick", at = @At(value = "FIELD", target = "Lnet/minecraft/block/entity/BeaconBlockEntity;beamSegments:Ljava/util/List;", opcode = org.objectweb.asm.Opcodes.GETFIELD))
    private static List<BeaconBlockEntity.BeamSegment> unbound$effectiveBeam(BeaconBlockEntity beacon) {
        var state = ((CanonicalBeacon.Tracked)beacon).unbound$beacon();
        var world = beacon.getWorld();
        boolean open = world != null && world.isClient ? state.clientAllows() : state.allows();
        return open ? ((CanonicalBeaconMixin)(Object)beacon).beamSegments : List.of();
    }
    @Inject(method = "getBeamSegments", at = @At("HEAD"), cancellable = true)
    private void unbound$visible(CallbackInfoReturnable<List<BeaconBlockEntity.BeamSegment>> cir) {
        if (world != null && (world.isClient ? !unbound$beacon.clientAllows() : !unbound$beacon.allows())) cir.setReturnValue(List.of());
    }
    @Inject(method = "writeNbt", at = @At("TAIL"))
    private void unbound$writeAuthority(NbtCompound nbt, CallbackInfo ci) {
        if (unbound$beacon.enabled()) {
            nbt.putBoolean(CanonicalBeacon.TAG, unbound$beacon.allows()); unbound$beacon.writeBase(nbt);
        }
    }
    @Inject(method = "readNbt", at = @At("TAIL"))
    private void unbound$readDisplay(NbtCompound nbt, CallbackInfo ci) {
        // A persisted/client display bit is never server authority.
        unbound$beacon.clientValue(nbt.contains(CanonicalBeacon.TAG), nbt.getBoolean(CanonicalBeacon.TAG));
        unbound$beacon.readBase(nbt);
    }
    @Redirect(method = "updateLevel", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/World;getBottomY()I"))
    private static int unbound$baseBottom(World receiver, World world, int x, int y, int z) { return CanonicalBeacon.baseBottom(world, x, y, z); }
    @Redirect(method = "updateLevel", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/World;getBlockState(Lnet/minecraft/util/math/BlockPos;)Lnet/minecraft/block/BlockState;"))
    private static BlockState unbound$baseState(World receiver, BlockPos position, World world, int x, int y, int z) {
        return CanonicalBeacon.baseState(world, position, x, y, z);
    }
    @Inject(method = "markRemoved", at = @At("HEAD"))
    private void unbound$releaseAuthority(CallbackInfo ci) { unbound$beacon.close(); }
}
