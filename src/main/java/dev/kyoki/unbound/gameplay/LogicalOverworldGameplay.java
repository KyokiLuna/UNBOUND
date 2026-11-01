package dev.kyoki.unbound.gameplay;

import dev.kyoki.unbound.worldgen.LogicalChunkGenerator;
import java.util.List;
import java.util.UUID;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Identifier;
import net.minecraft.village.ZombieSiegeManager;
import net.minecraft.world.PersistentState;
import net.minecraft.world.SaveProperties;
import net.minecraft.world.WanderingTraderManager;
import net.minecraft.world.level.ServerWorldProperties;
import net.minecraft.world.level.UnmodifiableLevelProperties;
import net.minecraft.world.spawner.CatSpawner;
import net.minecraft.world.spawner.PatrolSpawner;
import net.minecraft.world.spawner.PhantomSpawner;
import net.minecraft.world.spawner.Spawner;

/** Restores Overworld gameplay omitted by vanilla's extra-dimension construction path. */
public final class LogicalOverworldGameplay {
    private static final Identifier OVERWORLD = new Identifier("unbound", "overworld");
    private LogicalOverworldGameplay() { }

    public static boolean handles(ServerWorld world) {
        return world.getRegistryKey().getValue().equals(OVERWORLD)
                && world.getChunkManager().getChunkGenerator() instanceof LogicalChunkGenerator;
    }

    public static List<Spawner> spawners(ServerWorld world, List<Spawner> nativeSpawners) {
        if (!handles(world)) return nativeSpawners;
        var state = world.getPersistentStateManager().getOrCreate(TraderState::read, TraderState::new, "unbound_trader");
        var properties = traderProperties(world.getServer().getSaveProperties(),
                (ServerWorldProperties)world.getLevelProperties(), state);
        return createSpawners(properties);
    }

    static List<Spawner> createSpawners(ServerWorldProperties traderProperties) {
        return List.of(new PhantomSpawner(), new PatrolSpawner(), new CatSpawner(), new ZombieSiegeManager(),
                new WanderingTraderManager(traderProperties));
    }

    /** One primary clock/weather simulation remains authoritative; only explicit mutations forward. */
    public static boolean setTimeOfDay(ServerWorld world, long time) {
        if (!handles(world)) return false;
        world.getServer().getSaveProperties().getMainWorldProperties().setTimeOfDay(time);
        return true;
    }

    public static boolean setWeather(ServerWorld world, int clear, int rain, boolean raining, boolean thundering) {
        if (!handles(world)) return false;
        var properties = world.getServer().getSaveProperties().getMainWorldProperties();
        properties.setClearWeatherTime(clear); properties.setRainTime(rain); properties.setThunderTime(rain);
        properties.setRaining(raining); properties.setThundering(thundering);
        return true;
    }

    public static boolean resetWeather(ServerWorld world) {
        if (!handles(world)) return false;
        var properties = world.getServer().getSaveProperties().getMainWorldProperties();
        properties.setRainTime(0); properties.setRaining(false); properties.setThunderTime(0); properties.setThundering(false);
        return true;
    }

    /** /time already visits the writable primary world; a derived view must not add time again. */
    public static void commandTime(ServerWorld world, long time) {
        if (!handles(world)) world.setTimeOfDay(time);
    }

    static ServerWorldProperties traderProperties(SaveProperties save, ServerWorldProperties inherited, TraderState state) {
        // Every other derived property remains vanilla/read-only. In particular this adapter cannot
        // advance the shared clock or weather, nor share trader countdowns with the hidden primary.
        return new UnmodifiableLevelProperties(save, inherited) {
            @Override public int getWanderingTraderSpawnDelay() { return state.delay; }
            @Override public void setWanderingTraderSpawnDelay(int value) { state.delay = value; state.markDirty(); }
            @Override public int getWanderingTraderSpawnChance() { return state.chance; }
            @Override public void setWanderingTraderSpawnChance(int value) { state.chance = value; state.markDirty(); }
            @Override public UUID getWanderingTraderId() { return state.id; }
            @Override public void setWanderingTraderId(UUID value) { state.id = value; state.markDirty(); }
        };
    }

    static final class TraderState extends PersistentState {
        private int delay, chance;
        private UUID id;
        static TraderState read(NbtCompound saved) {
            var state = new TraderState(); state.delay = saved.getInt("delay"); state.chance = saved.getInt("chance");
            state.id = saved.containsUuid("trader") ? saved.getUuid("trader") : null; return state;
        }
        @Override public NbtCompound writeNbt(NbtCompound saved) {
            saved.putInt("delay", delay); saved.putInt("chance", chance);
            if (id != null) saved.putUuid("trader", id); else saved.remove("trader"); return saved;
        }
    }
}
