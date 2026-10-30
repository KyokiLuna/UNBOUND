package dev.kyoki.unbound.gameplay;

import dev.kyoki.unbound.frame.RebaseEngine;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.List;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerWorldEvents;
import net.minecraft.entity.boss.dragon.EnderDragonFight;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtOps;
import net.minecraft.server.world.ChunkTicketType;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Unit;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.PersistentState;

/** Vanilla's finite dragon arena belongs to the logical origin chart, with dimension-local durable fight data. */
public final class LogicalEndFight {
    private static final Map<ServerWorld,FightState> STATES = new IdentityHashMap<>();
    private LogicalEndFight() { }
    public static void register() {
        ServerWorldEvents.LOAD.register((server,world) -> { if (isEnd(world)) begin(world); });
        ServerTickEvents.START_WORLD_TICK.register(world -> { if (isEnd(world)) begin(world); });
        ServerTickEvents.END_WORLD_TICK.register(world -> { if (isEnd(world)) capture(world); });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> { for (ServerWorld world : server.getWorlds()) if (isEnd(world)) capture(world); });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> STATES.clear());
    }
    private static boolean isEnd(ServerWorld world) { return world.getRegistryKey().equals(PortalTravel.END); }
    private static FightState state(ServerWorld world) {
        return STATES.computeIfAbsent(world,w -> w.getPersistentStateManager().getOrCreate(FightState::read,FightState::new,"unbound_dragon_fight"));
    }
    private static void begin(ServerWorld world) {
        var frame = RebaseEngine.of(world.getServer()).frameOf(world);
        if (frame == null) return;
        FightState state = state(world);
        boolean active = frame.state().isZero() && !RebaseEngine.of(world.getServer()).busy(world);
        if (active) {
            if (state.fight == null) state.fight = new EnderDragonFight(world,world.getSeed(),state.data);
            world.setEnderDragonFight(state.fight);
        } else if (world.getEnderDragonFight() != null) {
            // Clear the native bar directly: ticking here could fast-forward a respawn or inspect the wrong chart.
            state.fight.bossBar.clearPlayers();
            world.getChunkManager().removeTicket(ChunkTicketType.DRAGON,new ChunkPos(0,0),9,Unit.INSTANCE);
            world.setEnderDragonFight(null);
            capture(world);
        }
    }
    private static void capture(ServerWorld world) {
        FightState state = state(world);
        if (state.fight == null) return;
        EnderDragonFight.Data nativeData = state.fight.toData();
        // Vanilla exposes its mutable gateway list from toData; compare detached snapshots for dirty tracking.
        EnderDragonFight.Data current = new EnderDragonFight.Data(nativeData.needsStateScanning(),nativeData.dragonKilled(),
                nativeData.previouslyKilled(),nativeData.isRespawning(),nativeData.dragonUUID(),nativeData.exitPortalLocation(),
                nativeData.gateways().map(List::copyOf));
        if (!current.equals(state.data)) { state.data = current; state.markDirty(); }
    }
    private static final class FightState extends PersistentState {
        EnderDragonFight.Data data = EnderDragonFight.Data.DEFAULT;
        EnderDragonFight fight;
        FightState() { markDirty(); }
        static FightState read(NbtCompound nbt) {
            FightState state = new FightState();
            state.data = EnderDragonFight.Data.CODEC.parse(NbtOps.INSTANCE,nbt).getOrThrow(false,message -> {});
            return state;
        }
        @Override public NbtCompound writeNbt(NbtCompound nbt) {
            return (NbtCompound)EnderDragonFight.Data.CODEC.encodeStart(NbtOps.INSTANCE,data).getOrThrow(false,message -> {});
        }
    }
}
