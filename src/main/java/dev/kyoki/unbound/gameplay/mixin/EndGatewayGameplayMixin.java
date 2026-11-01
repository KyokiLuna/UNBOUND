package dev.kyoki.unbound.gameplay.mixin;

import dev.kyoki.unbound.gameplay.LogicalEndGateways;
import dev.kyoki.unbound.gameplay.DeferredGameplayAddress;
import dev.kyoki.unbound.gameplay.GatewayLanding;
import dev.kyoki.unbound.spatial.GameplayPosition;
import net.minecraft.block.BlockState;
import net.minecraft.block.entity.EndGatewayBlockEntity;
import net.minecraft.entity.Entity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraft.world.BlockView;
import net.minecraft.world.gen.feature.EndGatewayFeatureConfig;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Native gateway lifecycle and geometry remain native; only exit identity/travel use exact logical addresses. */
@Mixin(EndGatewayBlockEntity.class)
public abstract class EndGatewayGameplayMixin implements LogicalEndGateways.TrackedGateway {
    @Shadow private BlockPos exitPortalPos;
    @Shadow private boolean exactTeleport;
    @Shadow private int teleportCooldown;
    @Unique private final DeferredGameplayAddress unbound$logicalExit=new DeferredGameplayAddress();
    @Unique private boolean unbound$selfRelative;
    @Shadow private static BlockPos setupExitPortalLocation(ServerWorld world,BlockPos pos){throw new AssertionError();}
    @Shadow private static BlockPos findBestPortalExitPos(World world,BlockPos pos){throw new AssertionError();}
    @Shadow private static BlockPos findExitPortalPos(BlockView world,BlockPos pos,int radius,boolean force){throw new AssertionError();}
    @Shadow private static void createPortal(ServerWorld world,BlockPos pos,EndGatewayFeatureConfig config){throw new AssertionError();}
    @Unique private void unbound$bindOwner(){if(((EndGatewayBlockEntity)(Object)this).getWorld() instanceof ServerWorld world)unbound$logicalExit.owner(world.getServer());}
    @Override public GameplayPosition unbound$exit(){
        unbound$bindOwner();
        GameplayPosition logical=unbound$logicalExit.value();
        if(logical==null&&exitPortalPos!=null){
            LogicalEndGateways.assigned((EndGatewayBlockEntity)(Object)this,exitPortalPos,exactTeleport);
            logical=unbound$logicalExit.value();
        }
        return logical;
    }
    @Override public boolean unbound$exact(){return exactTeleport;}
    @Override public void unbound$exit(GameplayPosition position,boolean exact){unbound$logicalExit.value(position);unbound$selfRelative=false;exactTeleport=exact;exitPortalPos=null;}
    @Override public byte[] unbound$exitDescriptor(){unbound$bindOwner();return unbound$logicalExit.save();}
    @Override public void unbound$exitDescriptor(byte[] stored){unbound$logicalExit.load(stored);exitPortalPos=null;}
    @Override public boolean unbound$selfRelative(){return unbound$selfRelative;}
    @Override public void unbound$selfRelative(boolean selfRelative){unbound$selfRelative=selfRelative;}
    @Override public void unbound$cooldown(int ticks){teleportCooldown=ticks;}
    @Override public BlockPos unbound$setupExit(ServerWorld world,BlockPos pos){return setupExitPortalLocation(world,pos);}
    @Override public BlockPos unbound$bestExit(World world,BlockPos pos){return findBestPortalExitPos(world,pos);}
    @Redirect(method="findBestPortalExitPos",at=@At(value="INVOKE",target="Lnet/minecraft/block/entity/EndGatewayBlockEntity;findExitPortalPos(Lnet/minecraft/world/BlockView;Lnet/minecraft/util/math/BlockPos;IZ)Lnet/minecraft/util/math/BlockPos;"))
    private static BlockPos unbound$nativeFrameView(BlockView view,BlockPos search,int radius,boolean force,World world,BlockPos center){
        return findExitPortalPos(GatewayLanding.view(world,center,view),search,radius,force);
    }
    @Override public void unbound$createPortal(ServerWorld world,BlockPos pos,EndGatewayFeatureConfig config){createPortal(world,pos,config);}
    @Inject(method="writeNbt",at=@At("TAIL"))
    private void unbound$saveExit(NbtCompound nbt,CallbackInfo ci){LogicalEndGateways.write((EndGatewayBlockEntity)(Object)this,nbt);}
    @Inject(method="readNbt",at=@At("TAIL"))
    private void unbound$loadExit(NbtCompound nbt,CallbackInfo ci){LogicalEndGateways.read((EndGatewayBlockEntity)(Object)this,nbt);}
    @Inject(method="setExitPortalPos",at=@At("TAIL"))
    private void unbound$captureExit(BlockPos pos,boolean exact,CallbackInfo ci){LogicalEndGateways.assigned((EndGatewayBlockEntity)(Object)this,pos,exact);}
    @Inject(method="tryTeleportingEntity",at=@At("HEAD"),cancellable=true)
    private static void unbound$logicalTravel(World world,BlockPos pos,BlockState state,Entity entity,EndGatewayBlockEntity gateway,CallbackInfo ci){
        if(LogicalEndGateways.tryTeleport(world,pos,state,entity,gateway))ci.cancel();
    }
}
