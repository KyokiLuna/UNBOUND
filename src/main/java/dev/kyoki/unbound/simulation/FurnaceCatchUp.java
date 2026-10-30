package dev.kyoki.unbound.simulation;

import net.minecraft.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.world.ServerWorld;

/** Exact native furnace transitions, with linear burn/cook intervals skipped in constant time. */
public final class FurnaceCatchUp {
    private FurnaceCatchUp() { }
    public static void advance(ServerWorld world,AbstractFurnaceBlockEntity furnace,long elapsed) {
        while(elapsed>0) {
            NbtCompound before=furnace.createNbt();
            AbstractFurnaceBlockEntity.tick(world,furnace.getPos(),world.getBlockState(furnace.getPos()),furnace);
            elapsed--;
            NbtCompound state=furnace.createNbt();
            int burn=state.getShort("BurnTime"),cook=state.getShort("CookTime"),total=state.getShort("CookTimeTotal");
            if(burn==0 && cook==0)return; // Native tick has proved the frozen inventory cannot start work.
            // Completing a recipe resets cookTime to zero even when the next input is ready.
            // Leave that boundary (and fuel/container inventory transitions) to another native tick.
            if(cook==0 && !before.getList("Items",10).equals(state.getList("Items",10)))continue;
            long skip;
            if(burn>0) {
                skip=Math.min(elapsed,burn-1L); // Leave the final fuel tick to vanilla (including new fuel/remainders).
                if(cook>0)skip=Math.min(skip,total-cook-1L); // Leave recipe completion to vanilla.
                if(skip<=0)continue;
                state.putShort("BurnTime",(short)(burn-skip));
                if(cook>0)state.putShort("CookTime",(short)(cook+skip));
            } else {
                skip=Math.min(elapsed,(cook+1L)/2);
                if(skip<=0)continue;
                state.putShort("CookTime",(short)Math.max(0,cook-2*skip));
            }
            furnace.readNbt(state);
            elapsed-=skip;
        }
        furnace.markDirty();
    }
}
