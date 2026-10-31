package dev.kyoki.unbound.simulation;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.block.BlockState;
import net.minecraft.block.CocoaBlock;
import net.minecraft.block.CropBlock;
import net.minecraft.block.NetherWartBlock;
import net.minecraft.block.SweetBerryBushBlock;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.WorldChunk;

/** Frozen age-crop catch-up using vanilla random-tick selection and native growth rules. */
public final class PlantCatchUp {
    private PlantCatchUp() { }
    private static boolean crop(BlockState state) {
        var b=state.getBlock();
        return b instanceof CropBlock || b instanceof NetherWartBlock || b instanceof CocoaBlock || b instanceof SweetBerryBushBlock;
    }
    public static boolean hasCrops(WorldChunk chunk) {
        for(ChunkSection section:chunk.getSectionArray()) {
            if(!section.hasRandomTicks() || !section.hasAny(PlantCatchUp::crop))continue;
            for(int y=0;y<16;y++)for(int z=0;z<16;z++)for(int x=0;x<16;x++)if(crop(section.getBlockState(x,y,z)))return true;
        }
        return false;
    }
    public static void advance(ServerWorld world,WorldChunk chunk,long elapsed,int speed) {
        long trials=CatchUpTiming.trials(elapsed,speed);
        if(trials==0)return;
        for(int sectionIndex=0;sectionIndex<chunk.getSectionArray().length;sectionIndex++)
            advanceSectionTrials(world,chunk,sectionIndex,trials);
    }
    public static void advanceSection(ServerWorld world,WorldChunk chunk,int sectionIndex,long elapsed,int speed) {
        long trials=CatchUpTiming.trials(elapsed,speed);
        if(trials>0)advanceSectionTrials(world,chunk,sectionIndex,trials);
    }
    private static void advanceSectionTrials(ServerWorld world,WorldChunk chunk,int sectionIndex,long trials) {
            Random random=world.random;
            ChunkSection section=chunk.getSectionArray()[sectionIndex];
            if(!section.hasRandomTicks() || !section.hasAny(PlantCatchUp::crop))return;
            var crops=new ArrayList<BlockPos>();
            int baseY=chunk.sectionIndexToCoord(sectionIndex)*16;
            for(int y=0;y<16;y++)for(int z=0;z<16;z++)for(int x=0;x<16;x++) {
                BlockState state=section.getBlockState(x,y,z);
                if(!crop(state)||!state.hasRandomTicks())continue;
                BlockPos pos=new BlockPos(chunk.getPos().getStartX()+x,baseY+y,chunk.getPos().getStartZ()+z);
                // Vanilla's crop and berry growth cannot occur below light9. Nether wart/cocoa do not require light.
                if(state.getBlock() instanceof CropBlock && world.getBaseLightLevel(pos,0)<9)continue;
                if(state.getBlock() instanceof SweetBerryBushBlock && world.getBaseLightLevel(pos.up(),0)<9)continue;
                crops.add(pos);
            }
            long remaining=trials;
            while(remaining>0 && !crops.isEmpty()) {
                long skip=CatchUpTiming.failuresBeforeHit(random,crops.size()/4096.0);
                if(skip>=remaining)break;
                remaining-=skip+1;
                int chosen=random.nextInt(crops.size());
                BlockPos pos=crops.get(chosen);
                BlockState before=world.getBlockState(pos);
                if(crop(before)&&before.hasRandomTicks())before.randomTick(world,pos,random);
                BlockState after=world.getBlockState(pos);
                if(!crop(after)||!after.hasRandomTicks())crops.remove(chosen);
            }
    }
}
