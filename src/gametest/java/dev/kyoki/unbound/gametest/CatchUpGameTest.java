package dev.kyoki.unbound.gametest;

import static dev.kyoki.unbound.gametest.RebaseHarness.*;
import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.frame.RebaseEngine;
import dev.kyoki.unbound.simulation.SimulationCatchUp;
import java.math.BigInteger;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.AbstractFurnaceBlock;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.block.CropBlock;
import net.minecraft.block.FarmlandBlock;
import net.minecraft.block.RedstoneLampBlock;
import net.minecraft.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.ChunkSerializer;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.WorldChunk;

/** Real pager unload/travel/reload; native crop growth, furnace work and scheduled lamp deadline. */
public final class CatchUpGameTest implements FabricGameTest {
    private static final int CX=17,CZ=19,Y=100;
    private static final BlockPos FURNACE=new BlockPos(CX*16+8,Y,CZ*16+8);
    private static final BlockPos LAMP=FURNACE.east(2);

    @GameTest(templateName=FabricGameTest.EMPTY_STRUCTURE,tickLimit=200000)
    public void furnaceCatchUpMatchesNative(TestContext c) {
        if(skip(c,"furnaceCatchUpMatchesNative","single","verify"))return;
        BlockPos a=c.getAbsolutePos(new BlockPos(2,3,2)),b=c.getAbsolutePos(new BlockPos(5,3,2));
        c.getWorld().setBlockState(a,Blocks.FURNACE.getDefaultState());
        c.getWorld().setBlockState(b,Blocks.FURNACE.getDefaultState());
        var fast=(AbstractFurnaceBlockEntity)c.getWorld().getBlockEntity(a);
        var nativeFurnace=(AbstractFurnaceBlockEntity)c.getWorld().getBlockEntity(b);
        c.assertTrue(fast!=null&&nativeFurnace!=null,"real native furnace controls");
        fast.setStack(0,new ItemStack(Items.RAW_IRON,8));fast.setStack(1,new ItemStack(Items.COAL));
        NbtCompound initial=fast.createNbt().copy();
        for(int elapsed:new int[]{1,199,200,201,399,400,401,1000,1701,20000}) {
            c.getWorld().setBlockState(a,Blocks.FURNACE.getDefaultState());c.getWorld().setBlockState(b,Blocks.FURNACE.getDefaultState());
            fast.readNbt(initial.copy());nativeFurnace.readNbt(initial.copy());
            dev.kyoki.unbound.simulation.FurnaceCatchUp.advance(c.getWorld(),fast,elapsed);
            for(int i=0;i<elapsed;i++)AbstractFurnaceBlockEntity.tick(c.getWorld(),b,c.getWorld().getBlockState(b),nativeFurnace);
            c.assertTrue(fast.createNbt().equals(nativeFurnace.createNbt()),"event skip must match every native field atelapsed="+elapsed+": "+fast.createNbt()+" / "+nativeFurnace.createNbt());
            c.assertTrue(c.getWorld().getBlockState(a).get(AbstractFurnaceBlock.LIT).equals(c.getWorld().getBlockState(b).get(AbstractFurnaceBlock.LIT)),"native lit transitions agree");
        }
        c.getWorld().setBlockState(a,Blocks.AIR.getDefaultState());c.getWorld().setBlockState(b,Blocks.AIR.getDefaultState());
        c.complete();
    }
    @GameTest(templateName=FabricGameTest.EMPTY_STRUCTURE,tickLimit=2000000)
    public void cropCatchUpMatchesNativeDistribution(TestContext c) {
        if(skip(c,"cropCatchUpMatchesNativeDistribution","single","verify"))return;
        ServerWorld world=flat(c);
        run(c,List.of(once(()->{
            int[] continuous=new int[8],frozen=new int[8];
            for(int sample=0;sample<4;sample++) {
                WorldChunk a=cropField(c,world,40+sample*3,50),b=cropField(c,world,40+sample*3,53);
                for(int tick=0;tick<10000;tick++)world.tickChunk(a,3);
                dev.kyoki.unbound.simulation.PlantCatchUp.advance(world,b,10000,3);
                countCrops(world,a,continuous);countCrops(world,b,frozen);
            }
            int n=java.util.Arrays.stream(continuous).sum(),m=java.util.Arrays.stream(frozen).sum();
            c.assertTrue(n==768&&m==768,"both independent native cohorts retain768 crops");
            double meanA=0,meanB=0,cdfA=0,cdfB=0,maximum=0;
            for(int age=0;age<8;age++) {
                meanA+=(double)age*continuous[age]/n;meanB+=(double)age*frozen[age]/m;
                cdfA+=(double)continuous[age]/n;cdfB+=(double)frozen[age]/m;maximum=Math.max(maximum,Math.abs(cdfA-cdfB));
            }
            System.out.println("UNBOUND_CROP_CATCHUP_NATIVE: continuous="+java.util.Arrays.toString(continuous)+" frozen="+java.util.Arrays.toString(frozen)+" mean="+meanA+"/"+meanB+" maxCDF="+maximum);
            c.assertTrue(Math.abs(meanA-meanB)<=0.35,"ordinary randomTickSpeed3 mean age agrees with native continuous growth within0.35 stages");
            c.assertTrue(maximum<=0.15,"ordinary crop age distributions agree within0.15 maximumCDF distance");
        })));
    }
    private static WorldChunk cropField(TestContext c,ServerWorld world,int cx,int cz) {
        WorldChunk chunk=(WorldChunk)world.getChunk(cx,cz,ChunkStatus.FULL,true);
        for(int x=1;x<=14;x++)for(int z=1;z<=14;z++) {
            BlockPos pos=new BlockPos(cx*16+x,Y,cz*16+z);
            boolean water=(x==4||x==12)&&(z==4||z==12);
            world.setBlockState(pos.down(),water?Blocks.WATER.getDefaultState():Blocks.FARMLAND.getDefaultState().with(FarmlandBlock.MOISTURE,7),Block.NOTIFY_LISTENERS);
            world.setBlockState(pos,water?Blocks.AIR.getDefaultState():Blocks.WHEAT.getDefaultState(),Block.NOTIFY_LISTENERS);
        }
        c.assertTrue(world.getBaseLightLevel(new BlockPos(cx*16+2,Y,cz*16+2),0)>=9,"real native light allows farm growth");
        return chunk;
    }
    private static void countCrops(ServerWorld world,WorldChunk chunk,int[] histogram) {
        for(int x=1;x<=14;x++)for(int z=1;z<=14;z++) {
            var state=world.getBlockState(new BlockPos(chunk.getPos().getStartX()+x,Y,chunk.getPos().getStartZ()+z));
            if(state.isOf(Blocks.WHEAT))histogram[state.get(CropBlock.AGE)]++;
        }
    }

    @GameTest(templateName=FabricGameTest.EMPTY_STRUCTURE,tickLimit=2000000)
    public void catchUpAfterReload(TestContext c) {
        if(skip(c,"catchUpAfterReload","single","verify"))return;
        ServerWorld world=flat(c);
        FrameState[] far=new FrameState[1];
        @SuppressWarnings("unchecked") CompletableFuture<RebaseEngine.Result>[] move=new CompletableFuture[1];
        WorldChunk[] before=new WorldChunk[1],after=new WorldChunk[1];
        NbtCompound[] initial=new NbtCompound[1];
        long[] frozen=new long[1],arrived=new long[1];
        ServerPlayerEntity[] player=new ServerPlayerEntity[1];
        run(c,List.of(
                once(()->{
                    far[0]=FrameState.zero(state(world).space()).moved(BigInteger.valueOf(7_629_394),BigInteger.valueOf(-7_629_394),BigInteger.ZERO);
                    move[0]=engine(world).requestUnoccupied(world,far[0]);
                }),
                ()->move[0].isDone(),
                once(()->{
                    c.assertTrue(move[0].join().ok(),"select fresh logical region near10^12");
                    before[0]=(WorldChunk)world.getChunk(CX,CZ,ChunkStatus.FULL,true);
                    for(int x=2;x<=4;x++)for(int z=2;z<=4;z++){
                        BlockPos pos=new BlockPos(CX*16+x,Y,CZ*16+z);
                        world.setBlockState(pos.down(),Blocks.FARMLAND.getDefaultState().with(FarmlandBlock.MOISTURE,7),Block.NOTIFY_LISTENERS);
                        world.setBlockState(pos,Blocks.WHEAT.getDefaultState(),Block.NOTIFY_LISTENERS);
                    }
                    world.setBlockState(FURNACE.down(),Blocks.STONE.getDefaultState());
                    world.setBlockState(FURNACE,Blocks.FURNACE.getDefaultState());
                    var furnace=(AbstractFurnaceBlockEntity)world.getBlockEntity(FURNACE);
                    c.assertTrue(furnace!=null,"real native furnace");
                    furnace.setStack(0,new ItemStack(Items.RAW_IRON,8));
                    furnace.setStack(1,new ItemStack(Items.COAL));
                    initial[0]=furnace.createNbt().copy();
                    world.setBlockState(LAMP,Blocks.REDSTONE_LAMP.getDefaultState().with(RedstoneLampBlock.LIT,true),Block.FORCE_STATE|Block.NOTIFY_LISTENERS);
                    world.scheduleBlockTick(LAMP,Blocks.REDSTONE_LAMP,200);
                    // A real native random-tick invocation records its actual configured rate. The
                    // chunk remains FULL33, so later world ticks cannot quietly simulate the farm.
                    world.tickChunk(before[0],4096);
                    frozen[0]=world.getTime();
                    NbtCompound saved=ChunkSerializer.serialize(world,before[0]);
                    c.assertTrue(saved.getLong(SimulationCatchUp.TIME_TAG)==frozen[0],"last actual simulation timestamp is saved");
                    c.assertTrue(saved.getInt(SimulationCatchUp.SPEED_TAG)==4096,"saved random tick rate follows the real native invocation");
                    move[0]=engine(world).requestUnoccupied(world,FrameState.zero(state(world).space()));
                }),
                ()->move[0].isDone(),
                once(()->{
                    c.assertTrue(move[0].join().ok(),"far farm must really unload through the pager");
                    c.assertTrue(state(world).isZero(),"active frame is physically elsewhere");
                }),
                ()->world.getTime()-frozen[0]>=400,
                once(()->move[0]=engine(world).requestUnoccupied(world,far[0])),
                ()->move[0].isDone(),
                once(()->{
                    c.assertTrue(move[0].join().ok(),"return to the saved far region");
                    after[0]=(WorldChunk)world.getChunk(CX,CZ,ChunkStatus.FULL,true);
                    c.assertTrue(after[0]!=before[0],"test must use a new native FULL object after real unload");
                    var tracked=(SimulationCatchUp.TrackedChunk)(Object)after[0];
                    c.assertTrue(tracked.unbound$catchUpPending(),"native FULL deserialization carries saved frozen work");
                    c.assertTrue(tracked.unbound$lastSimulation()==frozen[0],"last actual simulation timestamp survives pager: expected"+frozen[0]+" got"+tracked.unbound$lastSimulation());
                    var restoredFurnace=(AbstractFurnaceBlockEntity)world.getBlockEntity(FURNACE);
                    c.assertTrue(restoredFurnace!=null&&restoredFurnace.createNbt().equals(initial[0]),"unloaded FULL33 furnace must not secretly tick before or during frozen travel: "+(restoredFurnace==null?"missing":restoredFurnace.createNbt()));
                    player[0]=player(world.getServer(),world,"Phase5CatchUp",FURNACE.getX()+0.5,Y+2,FURNACE.getZ()+0.5);
                }),
                ()->{
                    boolean pending=((SimulationCatchUp.TrackedChunk)(Object)after[0]).unbound$catchUpPending();
                    if(pending) {
                        var furnace=(AbstractFurnaceBlockEntity)world.getBlockEntity(FURNACE);
                        c.assertTrue(furnace!=null&&furnace.createNbt().equals(initial[0]),"native block entity ticked before frozen catch-up activation: "+(furnace==null?"missing":furnace.createNbt())+" initial="+initial[0]+" currentTime="+world.getTime()+" frozenTime="+frozen[0]);
                    }
                    return !pending;
                },
                once(()->{
                    arrived[0]=world.getTime();
                    var actual=(AbstractFurnaceBlockEntity)world.getBlockEntity(FURNACE);
                    c.assertTrue(actual!=null,"saved native furnace is loaded");
                    var controlPos=c.getAbsolutePos(new BlockPos(5,3,5));
                    c.getWorld().setBlockState(controlPos,Blocks.FURNACE.getDefaultState());
                    var control=(AbstractFurnaceBlockEntity)c.getWorld().getBlockEntity(controlPos);
                    c.assertTrue(control!=null,"independent native continuously-ticked furnace control");
                    control.readNbt(initial[0].copy());
                    long elapsed=arrived[0]-frozen[0];
                    c.assertTrue(elapsed>=400,"far-region elapsed time is real server time");
                    for(long i=0;i<elapsed;i++)AbstractFurnaceBlockEntity.tick(c.getWorld(),controlPos,c.getWorld().getBlockState(controlPos),control);
                    NbtCompound a=actual.createNbt(),b=control.createNbt();
                    c.assertTrue(a.getList("Items",10).equals(b.getList("Items",10)),"catch-up fuel/input/output inventory matches native continuous simulation: "+a+" / "+b);
                    c.assertTrue(Math.abs(a.getShort("BurnTime")-b.getShort("BurnTime"))<=2,"fuel timing agrees within two native activation ticks: actual="+a+" control="+b+" frozen="+frozen[0]+" arrived="+arrived[0]);
                    c.assertTrue(Math.abs(a.getShort("CookTime")-b.getShort("CookTime"))<=2,"cook progress agrees within two native activation ticks: actual="+a+" control="+b+" frozen="+frozen[0]+" arrived="+arrived[0]);
                    c.assertTrue(a.getCompound("RecipesUsed").equals(b.getCompound("RecipesUsed")),"recipe accounting follows native crafting");
                    for(int x=2;x<=4;x++)for(int z=2;z<=4;z++){
                        var crop=world.getBlockState(new BlockPos(CX*16+x,Y,CZ*16+z));
                        c.assertTrue(crop.isOf(Blocks.WHEAT)&&crop.get(CropBlock.AGE)==7,"native crops reach maturity after400+ opportunities at4096randomTickSpeed");
                    }
                    NbtCompound once=actual.createNbt().copy();
                    world.disableTickSchedulers(after[0]);
                    c.assertTrue(once.equals(actual.createNbt()),"repeated native activation cannot apply frozen simulation twice");
                    c.getWorld().setBlockState(controlPos,Blocks.AIR.getDefaultState());
                }),
                ()->world.getTime()>=arrived[0]+2,
                once(()->{
                    c.assertFalse(world.getBlockState(LAMP).get(RedstoneLampBlock.LIT),"elapsed scheduled lamp deadline executes within two native world ticks, without restarting its200tick wait");
                    disconnect(world.getServer(),player[0]);
                })
        ));
    }
}
