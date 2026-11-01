package dev.kyoki.unbound.gametest;

import static dev.kyoki.unbound.gametest.RebaseHarness.*;
import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.frame.RebaseEngine;
import dev.kyoki.unbound.gameplay.EntityTransit;
import dev.kyoki.unbound.gameplay.LogicalEndGateways;
import dev.kyoki.unbound.gameplay.PortalTravel;
import dev.kyoki.unbound.gameplay.TeleportService;
import dev.kyoki.unbound.pager.mc.ServerEntityAccess;
import dev.kyoki.unbound.spatial.GameplayPosition;
import dev.kyoki.unbound.state.PositionShifter;
import java.math.BigInteger;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Blocks;
import net.minecraft.block.entity.EndGatewayBlockEntity;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.passive.PigEntity;
import net.minecraft.entity.projectile.thrown.EnderPearlEntity;
import net.minecraft.nbt.NbtHelper;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.World;
import net.minecraft.world.gen.feature.EndGatewayFeatureConfig;
import net.minecraft.world.gen.feature.Feature;

/** Actual native gateway generation/teleport dispatch, huge exact links, pearls, dormant mobs and forward island geometry. */
public final class LogicalGatewayGameTest implements FabricGameTest {
    private static final BlockPos GATE=new BlockPos(280,100,312),BACK=new BlockPos(104,50,4),FORWARD=new BlockPos(96,75,0);
    @GameTest(templateName=FabricGameTest.EMPTY_STRUCTURE,tickLimit=2000000)
    public void logicalEndGateways(TestContext c) {
        if(skip(c,"logicalEndGateways","single","verify"))return;
        ServerWorld world=flat(c);
        ServerWorld end=world.getServer().getWorld(PortalTravel.END);
        c.assertTrue(end!=null,"logical End exists for automatic gateway discovery");
        ServerPlayerEntity[] player=new ServerPlayerEntity[1];
        EndGatewayBlockEntity[] gateway=new EndGatewayBlockEntity[1];
        PigEntity[] pig=new PigEntity[1],forwardPig=new PigEntity[1];
        GameplayPosition[] source=new GameplayPosition[1];
        UUID[] mob=new UUID[1];
        NoExitControl[] unlinked=new NoExitControl[2];
        long[] controlTick=new long[1];
        @SuppressWarnings("unchecked") CompletableFuture<RebaseEngine.Result>[] move=new CompletableFuture[1];
        @SuppressWarnings("unchecked") CompletableFuture<TeleportService.Result>[] travel=new CompletableFuture[1];
        run(c,List.of(
                once(()->{
                    BigInteger n=BigInteger.TEN.pow(100);
                    move[0]=engine(world).requestUnoccupied(world,FrameState.zero(state(world).space()).moved(n,n.negate(),n));
                }),
                ()->move[0].isDone(),
                once(()->{
                    c.assertTrue(move[0].join().ok(),"select gateway source at10^100onallaxes");
                    var frame=state(world);
                    source[0]=GameplayPosition.capture(frame.space(),frame.origin().sectorX(),frame.ySector(),frame.origin().sectorZ(),GATE.getX(),GATE.getY(),GATE.getZ());
                    gateway[0]=generate(c,world,GATE,EndGatewayFeatureConfig.createConfig(new BlockPos(100,50,0),true));
                    var target=GameplayPosition.blocks(frame.space(),BigInteger.valueOf(100),BigInteger.valueOf(50),BigInteger.ZERO);
                    LogicalEndGateways.setExit(gateway[0],target,true);
                    var saved=gateway[0].createNbt().copy();
                    c.assertFalse(saved.contains("ExitPortal"),"a remote exit must not retain a meaningless physicalBlockPos");
                    var original=saved.getCompound(LogicalEndGateways.EXIT_TAG).copy();
                    PositionShifter.shiftDeep(saved,131072,-131072);
                    c.assertTrue(original.equals(saved.getCompound(LogicalEndGateways.EXIT_TAG)),"generic native position translation must not alter the exact logical gateway exit");
                    var decoded=new EndGatewayBlockEntity(GATE,Blocks.END_GATEWAY.getDefaultState());decoded.readNbt(saved);
                    c.assertTrue(((LogicalEndGateways.TrackedGateway)(Object)decoded).unbound$exit().equals(target),"native gateway NBT round-trip is exact");
                    player[0]=player(world.getServer(),world,"P5NativeGateway",GATE.getX()+4.5,GATE.getY()+4,GATE.getZ()+0.5);
                    player[0].setNoGravity(true);player[0].noClip=true;
                }),
                ()->((ServerEntityAccess)world).unbound$entityManager().isLoaded(new net.minecraft.util.math.ChunkPos(GATE).toLong()),
                once(()->{
                    pig[0]=EntityType.PIG.create(world);c.assertTrue(pig[0]!=null,"native far gateway mob");
                    pig[0].setAiDisabled(true);pig[0].setNoGravity(true);pig[0].setPosition(GATE.getX()+0.5,GATE.getY(),GATE.getZ()+0.5);pig[0].setCustomName(Text.literal("GatewayTransitPig"));
                    mob[0]=pig[0].getUuid();c.assertTrue(world.spawnEntity(pig[0]),"native source mob admitted");
                    EndGatewayBlockEntity.tryTeleportingEntity(world,GATE,world.getBlockState(GATE),pig[0],gateway[0]);
                }),
                ()->EntityTransit.ready(world.getServer(),mob[0]),
                once(()->{
                    c.assertTrue(state(world).ySector().toBigIntegerExact().equals(BigInteger.TEN.pow(100)),"remote mob uses a durable mailbox while the player keeps the source window");
                    c.assertTrue(pig[0].isRemoved(),"source mob is parked only after a durable native journal");
                }),
                ()->!gateway[0].needsCooldownBeforeTeleporting(),
                once(()->{
                    var pearl=new EnderPearlEntity(world,player[0]);pearl.setPosition(GATE.getX()+0.5,GATE.getY(),GATE.getZ()+0.5);
                    c.assertTrue(world.spawnEntity(pearl),"native pearl admitted at the gateway");
                    EndGatewayBlockEntity.tryTeleportingEntity(world,GATE,world.getBlockState(GATE),pearl,gateway[0]);
                    c.assertTrue(pearl.isRemoved(),"native gateway consumes a pearl and transfers its owner");
                }),
                ()->player[0].getWorld()==world&&!engine(world).busy(world)&&state(world).isZero()
                        &&Math.abs(player[0].getX()-100.5)<1e-9&&Math.abs(player[0].getZ()-0.5)<1e-9,
                ()->!EntityTransit.pending(world.getServer(),mob[0])&&world.getEntity(mob[0])!=null,
                once(()->{
                    Entity arrived=world.getEntity(mob[0]);
                    c.assertTrue(arrived.getCustomName()!=null&&arrived.getCustomName().getString().equals("GatewayTransitPig"),"native mob state arrives when the logical destination becomes active");
                    c.assertTrue(Math.abs(arrived.getX()-100.5)<1e-9&&Math.abs(arrived.getY()-50)<1e-9&&Math.abs(arrived.getZ()-0.5)<1e-9,"exact native gateway landing centers the block without narrowing its huge source");
                    arrived.remove(Entity.RemovalReason.CHANGED_DIMENSION);((ServerEntityAccess)world).unbound$entityManager().flush();
                    var back=generate(c,world,BACK,EndGatewayFeatureConfig.createConfig(BlockPos.ORIGIN,true));
                    LogicalEndGateways.setExit(back,source[0],true);
                    EndGatewayBlockEntity.tryTeleportingEntity(world,BACK,world.getBlockState(BACK),player[0],back);
                }),
                ()->player[0].getWorld()==world&&!engine(world).busy(world)&&state(world).ySector().toBigIntegerExact().equals(BigInteger.TEN.pow(100))
                        &&Math.abs(player[0].getX()-(GATE.getX()+0.5))<1e-9,
                once(()->{
                    var restored=world.getBlockEntity(GATE);
                    c.assertTrue(restored instanceof EndGatewayBlockEntity&&restored!=gateway[0],"real cold source gateway is reloaded as a new native block entity");
                    var exact=((LogicalEndGateways.TrackedGateway)restored).unbound$exit();
                    c.assertTrue(exact.x().absoluteBlock().toBigIntegerExact().equals(BigInteger.valueOf(100))&&exact.y().absoluteBlock().toBigIntegerExact().equals(BigInteger.valueOf(50)),"saved remote gateway link survives actual frame travel");
                    travel[0]=TeleportService.teleport(player[0],GameplayPosition.blocks(state(world).space(),BigInteger.ZERO,BigInteger.valueOf(80),BigInteger.ZERO));
                }),
                ()->travel[0].isDone(),
                once(()->{
                    c.assertTrue(travel[0].join().ok()&&state(world).isZero(),"return to the finite linked-gateway source chart");
                    nativeNbtLink(c,world);
                    ServerWorld nativeOverworld=world.getServer().getWorld(World.OVERWORLD);
                    c.assertTrue(nativeOverworld!=null&&nativeOverworld.getRegistryKey()==World.OVERWORLD,"actual native non-End control");
                    unlinked[0]=unlinked(c,nativeOverworld);
                    unlinked[1]=unlinked(c,world);
                    controlTick[0]=world.getTime();
                }),
                ()->world.getTime()>controlTick[0],
                once(()->{
                    for(var control:unlinked)assertUnlinked(c,control);
                    nativeEndDiscovery(c,world.getServer().getWorld(World.END));
                    travel[0]=TeleportService.teleport(player[0],GameplayPosition.blocks(state(end).space(),BigInteger.valueOf(96),BigInteger.valueOf(80),BigInteger.ZERO));
                }),
                ()->travel[0].isDone(),
                once(()->{
                    c.assertTrue(travel[0].join().ok()&&player[0].getWorld()==end&&state(end).isZero(),"automatic discovery uses the actual logical End origin chart");
                    player[0].teleport(end,96.5,80,0.5,0,0);player[0].setNoGravity(true);
                    gateway[0]=generate(c,end,FORWARD,EndGatewayFeatureConfig.createConfig());
                    forwardPig[0]=EntityType.PIG.create(end);c.assertTrue(forwardPig[0]!=null,"nearby native forward mob");
                    forwardPig[0].setAiDisabled(true);forwardPig[0].setNoGravity(true);forwardPig[0].setPosition(96.5,75,0.5);
                    c.assertTrue(end.spawnEntity(forwardPig[0]),"native forward traveller admitted");
                    EndGatewayBlockEntity.tryTeleportingEntity(end,FORWARD,end.getBlockState(FORWARD),forwardPig[0],gateway[0]);
                }),
                ()->((LogicalEndGateways.TrackedGateway)(Object)gateway[0]).unbound$exit()!=null,
                once(()->{
                    GameplayPosition exit=((LogicalEndGateways.TrackedGateway)(Object)gateway[0]).unbound$exit();
                    var local=exit.project(BigInteger.ZERO,BigInteger.ZERO,BigInteger.ZERO);
                    var returnGateway=end.getBlockEntity(BlockPos.ofFloored(local.x(),local.y(),local.z()));
                    c.assertTrue(returnGateway instanceof EndGatewayBlockEntity,"actual native forward search builds a return gateway");
                    var back=((LogicalEndGateways.TrackedGateway)returnGateway).unbound$exit();
                    c.assertTrue(back!=null&&back.x().absoluteBlock().toBigIntegerExact().equals(BigInteger.valueOf(96))&&back.y().absoluteBlock().toBigIntegerExact().equals(BigInteger.valueOf(75)),"native return gateway stores its exact logical source");
                    BlockPos center=BlockPos.ofFloored(local.x(),local.y(),local.z());
                    BlockPos expected=nativeFrameLanding(c,end,center);
                    c.assertTrue(forwardPig[0].getX()==expected.getX()+0.5&&forwardPig[0].getY()==expected.getY()&&forwardPig[0].getZ()==expected.getZ()+0.5,
                            "breakable gateway landing equals actual native search with its original BEDROCK frame");
                    c.assertTrue(forwardPig[0].getX()>500&&forwardPig[0].getY()<local.y(),"native forward mob lands on the generated island, outside the gateway's bedrock cap");
                    var ordinaryObsidian=center.add(4,5,0);var previous=end.getBlockState(ordinaryObsidian);
                    try{
                        end.setBlockState(ordinaryObsidian,Blocks.OBSIDIAN.getDefaultState());
                        var nativeAccess=(LogicalEndGateways.TrackedGateway)(Object)returnGateway;
                        c.assertTrue(nativeAccess.unbound$bestExit(end,center).equals(ordinaryObsidian.up()),
                                "ordinary obsidian outside the authored gateway frame remains eligible for native landing");
                    }finally{end.setBlockState(ordinaryObsidian,previous);}
                    forwardPig[0].remove(Entity.RemovalReason.CHANGED_DIMENSION);disconnect(world.getServer(),player[0]);
                })
        ));
    }
    private record NoExitControl(ServerWorld world,EndGatewayBlockEntity gateway,PigEntity pig) { }
    private static BlockPos nativeFrameLanding(TestContext c,ServerWorld world,BlockPos center){
        var originals=new LinkedHashMap<BlockPos,net.minecraft.block.BlockState>();
        // Native EndGatewayFeature overwrites this entire 3x5x3 box: only its twelve frame cells are OBSIDIAN.
        for(BlockPos mutable:BlockPos.iterate(center.add(-1,-2,-1),center.add(1,2,1))){
            BlockPos position=mutable.toImmutable();var state=world.getBlockState(position);
            if(state.isOf(Blocks.OBSIDIAN))originals.put(position,state);
        }
        c.assertTrue(originals.size()==12,"independent native oracle identifies the complete authored breakable frame");
        try{
            originals.keySet().forEach(position->world.setBlockState(position,Blocks.BEDROCK.getDefaultState()));
            var access=(LogicalEndGateways.TrackedGateway)(Object)world.getBlockEntity(center);
            return access.unbound$bestExit(world,center); // Every original frame cell now takes native's unchanged BEDROCK exclusion.
        }finally{originals.forEach(world::setBlockState);}
    }
    private static void nativeNbtLink(TestContext c,ServerWorld world) {
        var source=FORWARD.add(0,0,4);var exit=source.add(12,0,0);
        var nbt=new NbtCompound();nbt.put("ExitPortal",NbtHelper.fromBlockPos(exit));nbt.putBoolean("ExactTeleport",true);
        // Native command/deserialization order supplies NBT before the block entity has its world.
        var loaded=new EndGatewayBlockEntity(source,Blocks.END_GATEWAY.getDefaultState());loaded.readNbt(nbt);
        c.assertTrue(((LogicalEndGateways.TrackedGateway)(Object)loaded).unbound$exit()==null,
                "native explicit exit waits for actual frame ownership");
        world.setBlockState(source,Blocks.END_GATEWAY.getDefaultState());world.addBlockEntity(loaded);
        PigEntity pig=EntityType.PIG.create(world);c.assertTrue(pig!=null,"native-NBT linked non-End mob");
        pig.setNoGravity(true);pig.setPosition(source.getX()+0.5,source.getY(),source.getZ()+0.5);
        EndGatewayBlockEntity.tryTeleportingEntity(world,source,world.getBlockState(source),pig,loaded);
        c.assertTrue(pig.getX()==exit.getX()+0.5&&pig.getY()==exit.getY()&&pig.getZ()==exit.getZ()+0.5,
                "native ExitPortal NBT remains an explicit link outside the End");
        var saved=loaded.createNbt();
        c.assertTrue(saved.contains(LogicalEndGateways.EXIT_TAG)&&!saved.contains("ExitPortal"),
                "resolved native link persists exact authority without translating it twice");
        var custom=((LogicalEndGateways.TrackedGateway)(Object)loaded).unbound$exit();
        var conflicting=saved.copy();conflicting.put("ExitPortal",NbtHelper.fromBlockPos(exit.add(100,0,0)));
        var restored=new EndGatewayBlockEntity(source,Blocks.END_GATEWAY.getDefaultState());restored.readNbt(conflicting);restored.setWorld(world);
        c.assertTrue(custom.equals(((LogicalEndGateways.TrackedGateway)(Object)restored).unbound$exit()),
                "deferred custom descriptor takes priority over conflicting native NBT");
        pig.remove(Entity.RemovalReason.DISCARDED);
    }
    private static NoExitControl unlinked(TestContext c,ServerWorld world) {
        var gateway=generate(c,world,FORWARD,EndGatewayFeatureConfig.createConfig());
        PigEntity pig=EntityType.PIG.create(world);c.assertTrue(pig!=null,"native unlinked gateway control mob");
        pig.setAiDisabled(true);pig.setNoGravity(true);pig.setPosition(96.5,75,0.5);
        EndGatewayBlockEntity.tryTeleportingEntity(world,FORWARD,world.getBlockState(FORWARD),pig,gateway);
        return new NoExitControl(world,gateway,pig);
    }
    private static void assertUnlinked(TestContext c,NoExitControl control) {
        c.assertTrue(control.pig().getX()==96.5&&control.pig().getY()==75&&control.pig().getZ()==0.5,
                "unlinked non-End gateway does not teleport in "+control.world().getRegistryKey().getValue());
        c.assertTrue(((LogicalEndGateways.TrackedGateway)(Object)control.gateway()).unbound$exit()==null
                        &&!control.gateway().createNbt().contains("ExitPortal"),"unlinked non-End gateway does not discover an exit");
        c.assertTrue(control.gateway().needsCooldownBeforeTeleporting(),"native non-End no-op still starts its cooldown");
        control.pig().remove(Entity.RemovalReason.DISCARDED);
    }
    private static void nativeEndDiscovery(TestContext c,ServerWorld end) {
        c.assertTrue(end!=null&&end.getRegistryKey()==World.END,"actual native End discovery control");
        var gateway=generate(c,end,FORWARD,EndGatewayFeatureConfig.createConfig());
        PigEntity pig=EntityType.PIG.create(end);c.assertTrue(pig!=null,"native End discovery mob");
        pig.setAiDisabled(true);pig.setNoGravity(true);pig.setPosition(96.5,75,0.5);
        EndGatewayBlockEntity.tryTeleportingEntity(end,FORWARD,end.getBlockState(FORWARD),pig,gateway);
        var saved=gateway.createNbt();
        c.assertTrue(saved.contains("ExitPortal"),"actual native End discovers an exit");
        BlockPos exit=NbtHelper.toBlockPos(saved.getCompound("ExitPortal"));
        var back=end.getBlockEntity(exit);
        c.assertTrue(back instanceof EndGatewayBlockEntity,"actual native End builds a return gateway");
        c.assertTrue(FORWARD.equals(NbtHelper.toBlockPos(back.createNbt().getCompound("ExitPortal"))),"native return gateway points to its actual source");
        c.assertTrue(pig.getX()>500&&pig.getY()<exit.getY(),"native End landing uses the island outside the gateway cap");
        pig.remove(Entity.RemovalReason.DISCARDED);
    }
    private static EndGatewayBlockEntity generate(TestContext c,ServerWorld world,BlockPos pos,EndGatewayFeatureConfig config) {
        c.assertTrue(Feature.END_GATEWAY.generateIfValid(config,world,world.getChunkManager().getChunkGenerator(),Random.create(1234),pos),"actual native gateway feature generation");
        var entity=world.getBlockEntity(pos);c.assertTrue(entity instanceof EndGatewayBlockEntity,"native gateway block entity exists");return (EndGatewayBlockEntity)entity;
    }
}
