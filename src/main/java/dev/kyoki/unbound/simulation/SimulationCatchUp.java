package dev.kyoki.unbound.simulation;

import dev.kyoki.unbound.frame.RebaseEngine;
import java.util.ArrayList;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.minecraft.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.world.GameRules;
import net.minecraft.world.chunk.WorldChunk;

/** Last actual simulation tick follows saved chunks through the logical pager, never the physical address. */
public final class SimulationCatchUp {
    public static final String TIME_TAG="unbound:simulation_time";
    public static final String SPEED_TAG="unbound:random_tick_speed";
    public interface TrackedChunk {
        long unbound$lastSimulation();
        int unbound$randomTickSpeed();
        void unbound$simulation(long time,int randomTickSpeed,boolean pending);
        boolean unbound$catchUpPending();
        boolean unbound$simulationRead();
        void unbound$simulationRead(boolean value);
    }
    public interface PendingScheduler { void unbound$restoreSavedEpoch(long savedTime); }
    private SimulationCatchUp() { }
    public static void register() {
        ServerChunkEvents.CHUNK_UNLOAD.register((world,chunk)->{
            if(logical(world) && (tracked(chunk).unbound$lastSimulation()>=0 || CanonicalPageSimulation.hasClock(chunk)) && hasWork(chunk))chunk.setNeedsSaving(true);
        });
    }
    private static boolean logical(ServerWorld world){return RebaseEngine.isUnbound(world.getRegistryKey());}
    private static TrackedChunk tracked(WorldChunk chunk){return (TrackedChunk)(Object)chunk;}
    public static void simulated(ServerWorld world,WorldChunk chunk,int randomTickSpeed) {
        if(!logical(world))return;
        if(CanonicalPageSimulation.simulated(chunk,world.getTime(),randomTickSpeed))return;
        tracked(chunk).unbound$simulation(world.getTime(),Math.max(0,randomTickSpeed),false);
    }
    public static void serialized(ServerWorld world,WorldChunk chunk,NbtCompound nbt) {
        if(!logical(world))return;
        if(CanonicalPageSimulation.serialized(chunk,nbt))return;
        TrackedChunk tracked=tracked(chunk);
        if(tracked.unbound$lastSimulation()>=0 && hasWork(chunk)) {
            nbt.putLong(TIME_TAG,tracked.unbound$lastSimulation());
            nbt.putInt(SPEED_TAG,tracked.unbound$randomTickSpeed());
        }
    }
    public static void restored(ServerWorld world,WorldChunk chunk,NbtCompound nbt) {
        if(!logical(world))return;
        if(CanonicalPageSimulation.restored(chunk,nbt))return;
        if(!nbt.contains(TIME_TAG,NbtElement.LONG_TYPE))return;
        TrackedChunk tracked=tracked(chunk);
        if(tracked.unbound$simulationRead())return; // Captured deserialize scopes may invoke native deserialize recursively.
        tracked.unbound$simulationRead(true);
        int speed=nbt.contains(SPEED_TAG,NbtElement.INT_TYPE)?nbt.getInt(SPEED_TAG):world.getGameRules().getInt(GameRules.RANDOM_TICK_SPEED);
        tracked.unbound$simulation(nbt.getLong(TIME_TAG),Math.max(0,speed),true);
        // Vanilla serializes absolute queue deadlines relative to LastUpdate, which can differ
        // from the last simulation tick. Restore that epoch exactly, before later callbacks or
        // another save can mix old relative entries with newly absolute gameplay entries.
        if(nbt.contains("LastUpdate",NbtElement.LONG_TYPE)) {
            long savedTime=nbt.getLong("LastUpdate");
            ((PendingScheduler)chunk.getBlockTickScheduler()).unbound$restoreSavedEpoch(savedTime);
            ((PendingScheduler)chunk.getFluidTickScheduler()).unbound$restoreSavedEpoch(savedTime);
        }
    }
    /** Called once immediately before native pending relative queues activate into absolute world time. */
    public static void activate(ServerWorld world,WorldChunk chunk,long now) {
        if(!logical(world))return;
        if(CanonicalPageSimulation.activate(world,chunk,now))return;
        TrackedChunk tracked=tracked(chunk);
        if(!tracked.unbound$catchUpPending())return;
        long elapsed=CatchUpTiming.elapsed(tracked.unbound$lastSimulation(),now);
        int speed=tracked.unbound$randomTickSpeed();
        tracked.unbound$simulation(now,world.getGameRules().getInt(GameRules.RANDOM_TICK_SPEED),false);
        if(elapsed==0)return;
        // Native post-processing has materialized packed block entities before this activation point.
        for(var entity:new ArrayList<>(chunk.getBlockEntities().values()))
            if(entity instanceof AbstractFurnaceBlockEntity furnace)FurnaceCatchUp.advance(world,furnace,elapsed);
        PlantCatchUp.advance(world,chunk,elapsed,speed);
        chunk.setNeedsSaving(true);
    }
    private static boolean hasWork(WorldChunk chunk) {
        if(chunk.getBlockTickScheduler().getTickCount()>0 || chunk.getFluidTickScheduler().getTickCount()>0)return true;
        for(var entity:chunk.getBlockEntities().values())if(entity instanceof AbstractFurnaceBlockEntity)return true;
        return PlantCatchUp.hasCrops(chunk);
    }
}
