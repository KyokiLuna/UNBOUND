package dev.kyoki.unbound.gameplay;

import dev.kyoki.unbound.frame.RebaseEngine;
import dev.kyoki.unbound.pager.mc.RuntimeWindows;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.List;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerWorldEvents;
import net.minecraft.entity.boss.dragon.EnderDragonFight;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtOps;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.server.world.ChunkTicketType;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Unit;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.PersistentState;
import net.minecraft.world.World;
import net.minecraft.world.dimension.DimensionTypes;

/** Vanilla's finite dragon arena belongs to the logical origin chart, with dimension-local durable fight data. */
public final class LogicalEndFight {
    private static final Map<ServerWorld,FightState> STATES = new IdentityHashMap<>();
    private LogicalEndFight() { }
    public static void register() {
        ServerWorldEvents.LOAD.register((server,world) -> { if (isEnd(world)) begin(world); });
        ServerTickEvents.START_WORLD_TICK.register(world -> { if (isEnd(world)) begin(world); });
        ServerTickEvents.END_WORLD_TICK.register(world -> { if (world.getRegistryKey() == PortalTravel.END) capture(world); });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> { for (ServerWorld world : server.getWorlds()) if (isEnd(world)) capture(world); });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> STATES.clear());
    }
    @FunctionalInterface
    interface Resident {
        boolean full(int x, int z);
    }

    // The initial portal search reads every column. Subsequent checks use the native
    // +Z edge, and createDragon may also read the center. All are physical chunks
    // relative to the zero-origin controller installed by begin().
    static boolean ready(boolean discovery, Resident resident) {
        if (!discovery && !resident.full(0, 0)) return false;
        for (int x = -8; x <= 8; x++) {
            for (int z = 8; z >= (discovery ? -8 : 8); z--) {
                if (!resident.full(x, z)) return false;
            }
        }
        return true;
    }

    /** A miss yields this tick. Vanilla owns the existing DRAGON ticket and all level checks. */
    public static boolean waiting(ServerWorld world, EnderDragonFight fight, boolean discovery) {
        var state = STATES.get(world);
        if (state == null || state.fight != fight || world.getEnderDragonFight() != fight) return false;
        return !ready(discovery, state.resident);
    }

    private static boolean isEnd(ServerWorld world) {
        if (world.getRegistryKey() == PortalTravel.END) return true;
        if (world.getRegistryKey() != World.END || !RebaseEngine.isUnbound(world)) return false;
        // Preserve the native constructor's type predicate across the runtime window.
        if (world.getDimensionEntry().matchesKey(DimensionTypes.THE_END)) return true;
        var source = ((RuntimeWindows.Origin)(Object)world.getDimension()).unbound$windowSource();
        return source != null && source == world.getRegistryManager().get(RegistryKeys.DIMENSION_TYPE).get(DimensionTypes.THE_END);
    }
    private static FightState state(ServerWorld world) {
        return STATES.computeIfAbsent(world, w -> {
            if (w.getRegistryKey() != World.END)
                return w.getPersistentStateManager().getOrCreate(FightState::read,FightState::new,"unbound_dragon_fight");
            // level.dat is the only durable owner of the native fight.
            var result = new FightState();
            result.data = snapshot(w.getServer().getSaveProperties().getDragonFight());
            result.fight = w.getEnderDragonFight();
            return result;
        });
    }
    private static void begin(ServerWorld world) {
        var frame = RebaseEngine.of(world.getServer()).frameOf(world);
        if (frame == null) return;
        FightState state = state(world);
        boolean active = frame.state().isZero() && !RebaseEngine.of(world.getServer()).busy(world);
        if (active) {
            if (state.resident == null)
                state.resident = (x, z) -> world.getChunkManager().getWorldChunk(x, z) != null;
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
        var current = snapshot(state.fight.toData());
        if (world.getRegistryKey() == World.END) world.getServer().getSaveProperties().setDragonFight(current);
        else state.update(current);
    }

    /** Called just before vanilla flushes the world's persistent states. */
    public static EnderDragonFight.Data saveLevel(ServerWorld world, EnderDragonFight.Data data) {
        if (!isEnd(world)) return data;
        var current = snapshot(data);
        if (world.getRegistryKey() == World.END) return current;
        state(world).update(current);
        return null; // The bundled arena must never replace the native level.dat record.
    }

    private static EnderDragonFight.Data snapshot(EnderDragonFight.Data data) {
        // Vanilla exposes a mutable gateway list from toData.
        return new EnderDragonFight.Data(data.needsStateScanning(), data.dragonKilled(), data.previouslyKilled(),
                data.isRespawning(), data.dragonUUID(), data.exitPortalLocation(), data.gateways().map(List::copyOf));
    }

    private static final class FightState extends PersistentState {
        EnderDragonFight.Data data = EnderDragonFight.Data.DEFAULT;
        EnderDragonFight fight;
        Resident resident;
        FightState() { markDirty(); }
        void update(EnderDragonFight.Data current) {
            if (!current.equals(data)) { data = current; markDirty(); }
        }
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
