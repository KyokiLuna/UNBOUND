package dev.kyoki.unbound.gameplay;

import dev.kyoki.unbound.worldgen.BedrockPolicy;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.entity.EndGatewayBlockEntity;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.fluid.FluidState;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.BlockView;
import net.minecraft.world.World;

/** The native landing scan must still exclude the gateway's authored, now breakable frame. */
public final class GatewayLanding {
    private GatewayLanding(){ }

    public static BlockView view(World world,BlockPos center,BlockView original){
        if(original!=world||!(world instanceof ServerWorld server)||!server.getBlockState(center).isOf(Blocks.END_GATEWAY)
                ||!(server.getBlockEntity(center) instanceof EndGatewayBlockEntity))return original;
        BlockState replacement=BedrockPolicy.featureState(server,Blocks.BEDROCK.getDefaultState());
        if(replacement.isOf(Blocks.BEDROCK))return original;
        BlockPos anchor=center.toImmutable();
        return new BlockView(){
            @Override public BlockState getBlockState(BlockPos position){
                BlockState actual=original.getBlockState(position);
                if(!actual.equals(replacement))return actual;
                int x=Math.abs(position.getX()-anchor.getX());
                int y=Math.abs(position.getY()-anchor.getY());
                int z=Math.abs(position.getZ()-anchor.getZ());
                // EndGatewayFeature.generate: center tips at +/-2, cross-shaped frames at +/-1.
                boolean authored=x<=1&&z<=1&&(y==2&&x==0&&z==0||y==1&&(x==0||z==0));
                return authored?Blocks.BEDROCK.getDefaultState():actual;
            }
            @Override public BlockEntity getBlockEntity(BlockPos position){return original.getBlockEntity(position);}
            @Override public FluidState getFluidState(BlockPos position){return original.getFluidState(position);}
            @Override public int getBottomY(){return original.getBottomY();}
            @Override public int getHeight(){return original.getHeight();}
        };
    }
}
