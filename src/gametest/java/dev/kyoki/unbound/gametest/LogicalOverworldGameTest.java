package dev.kyoki.unbound.gametest;

import static dev.kyoki.unbound.gametest.RebaseHarness.*;

import dev.kyoki.unbound.gameplay.LogicalOverworldGameplay;
import dev.kyoki.unbound.gameplay.LogicalSiegeAnchors;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.advancement.criterion.ChangedDimensionCriterion;
import net.minecraft.predicate.NumberRange;
import net.minecraft.predicate.entity.LocationPredicate;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.server.command.TimeCommand;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.Identifier;
import net.minecraft.village.ZombieSiegeManager;
import net.minecraft.world.GameRules;
import net.minecraft.world.WanderingTraderManager;
import net.minecraft.world.World;
import net.minecraft.world.level.ServerWorldProperties;
import net.minecraft.world.spawner.CatSpawner;
import net.minecraft.world.spawner.PatrolSpawner;
import net.minecraft.world.spawner.PhantomSpawner;
import net.minecraft.world.spawner.Spawner;

/** Actual native construction, explicit sleep/weather callbacks and shared-clock command behavior. */
public final class LogicalOverworldGameTest implements FabricGameTest {
    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 1000)
    public void semanticDimensionPredicatesKeepCustomWorldsExact(TestContext c) {
        if (skip(c, "semanticDimensionPredicatesKeepCustomWorldsExact", "single", "verify")) return;
        var server = c.getWorld().getServer();
        var nativeKeys = List.of(World.OVERWORLD, World.NETHER, World.END);
        var logicalKeys = List.of(key("overworld"), key("the_nether"), key("the_end"));
        for (int expected = 0; expected < 3; expected++) for (int actual = 0; actual < 3; actual++) {
            var logical = server.getWorld(logicalKeys.get(actual)); c.assertTrue(logical != null, "native logical dimension exists");
            c.assertTrue(ChangedDimensionCriterion.Conditions.to(nativeKeys.get(expected)).matches(World.OVERWORLD, logicalKeys.get(actual))
                            == (expected == actual), "actual native dimension criterion recognizes only its logical counterpart");
            c.assertTrue(LocationPredicate.dimension(nativeKeys.get(expected)).test(logical, 0, 64, 0) == (expected == actual),
                    "actual native location predicate recognizes only its logical counterpart");
            c.assertTrue(!ChangedDimensionCriterion.Conditions.to(logicalKeys.get(expected)).matches(World.OVERWORLD, nativeKeys.get(actual)),
                    "an explicitly logical custom criterion stays exact rather than accepting a native world");
        }
        var logical = server.getWorld(logicalKeys.get(0)); var custom = key("testflat");
        c.assertTrue(!ChangedDimensionCriterion.Conditions.to(World.OVERWORLD).matches(World.NETHER, custom)
                        && !LocationPredicate.dimension(custom).test(logical, 0, 64, 0),
                "arbitrary custom dimensions never inherit vanilla semantics by namespace alone");
        c.assertTrue(ChangedDimensionCriterion.Conditions.create(World.OVERWORLD, World.NETHER)
                        .matches(logicalKeys.get(0), logicalKeys.get(1)), "actual native from/to constraints both use semantic matching");
        c.assertTrue(!LocationPredicate.Builder.create().dimension(World.OVERWORLD).y(NumberRange.FloatRange.atLeast(100))
                        .build().test(logical, 0, 64, 0), "native location checks after dimension matching still apply");
        c.complete();
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void logicalOverworldNativePropertiesAndSpawners(TestContext c) {
        if (skip(c, "logicalOverworldNativePropertiesAndSpawners", "single", "verify")) return;
        var server = c.getWorld().getServer();
        var world = server.getWorld(RegistryKey.of(RegistryKeys.WORLD, new Identifier("unbound", "overworld")));
        c.assertTrue(world != null, "playable logical Overworld exists");
        run(c, List.of(once(() -> {
            var main = server.getSaveProperties().getMainWorldProperties(); var nativeWorld = server.getOverworld();
            long time = main.getTime(), day = main.getTimeOfDay();
            int clear = main.getClearWeatherTime(), rain = main.getRainTime(), thunder = main.getThunderTime();
            boolean raining = main.isRaining(), thundering = main.isThundering();
            boolean traders = server.getGameRules().getBoolean(GameRules.DO_TRADER_SPAWNING);
            boolean daylight = server.getGameRules().getBoolean(GameRules.DO_DAYLIGHT_CYCLE);
            boolean weather = server.getGameRules().getBoolean(GameRules.DO_WEATHER_CYCLE);
            String[] gradients = {"rainGradientPrev", "rainGradient", "thunderGradientPrev", "thunderGradient"};
            Object[] previousGradients = new Object[gradients.length];
            for (int i = 0; i < gradients.length; i++) previousGradients[i] = field(world, gradients[i]);
            int loaded = world.getChunkManager().getLoadedChunkCount();
            int primaryDelay = main.getWanderingTraderSpawnDelay(), primaryChance = main.getWanderingTraderSpawnChance();
            var primaryId = main.getWanderingTraderId();
            var spawners = spawners(world); var nativeSpawners = spawners(nativeWorld);
            c.assertTrue(LogicalOverworldGameplay.handles(world) && !LogicalOverworldGameplay.handles(nativeWorld),
                    "only the exact playable logical Overworld receives the restored behavior");
            c.assertTrue(spawners.stream().map(Object::getClass).toList().equals(List.of(PhantomSpawner.class,
                            PatrolSpawner.class, CatSpawner.class, ZombieSiegeManager.class, WanderingTraderManager.class)),
                    "actual ServerWorld constructor installs all five native special spawners in vanilla order");
            for (int i = 0; i < spawners.size(); i++)
                c.assertTrue(spawners.get(i) != nativeSpawners.get(i), "native and logical spawners retain independent runtime state");
            c.assertTrue(spawners.get(3) instanceof LogicalSiegeAnchors.Access,
                    "actual native siege start is registered for exact runtime ownership");
            var trader = (WanderingTraderManager)spawners.get(4);
            var traderProperties = (ServerWorldProperties)field(trader, "properties");
            int delay = traderProperties.getWanderingTraderSpawnDelay(), chance = traderProperties.getWanderingTraderSpawnChance();
            var id = traderProperties.getWanderingTraderId();
            int timer = (int)field(trader, "spawnTimer"), runtimeDelay = (int)field(trader, "spawnDelay");
            int runtimeChance = (int)field(trader, "spawnChance");
            try {
                server.getGameRules().get(GameRules.DO_DAYLIGHT_CYCLE).set(true, server);
                server.getGameRules().get(GameRules.DO_WEATHER_CYCLE).set(true, server);
                world.setTimeOfDay(13000);
                c.assertTrue(main.getTimeOfDay() == 13000 && world.getTimeOfDay() == 13000,
                        "native explicit setter, used by sleeping, updates the single shared clock");
                TimeCommand.executeAdd(server.getCommandSource(), 37);
                c.assertTrue(main.getTimeOfDay() == 13037 && world.getTimeOfDay() == 13037,
                        "actual native /time add visits derived worlds without adding twice");
                TimeCommand.executeSet(server.getCommandSource(), 18000);
                c.assertTrue(main.getTimeOfDay() == 18000, "actual native /time set remains exact");
                invoke(world, "tickTime");
                c.assertTrue(main.getTime() == time && main.getTimeOfDay() == 18000,
                        "logical world never runs a second game/day clock");

                world.setWeather(0, 600, true, true);
                c.assertTrue(main.isRaining() && main.isThundering() && main.getRainTime() == 600 && main.getThunderTime() == 600,
                        "native setWeather, used by /weather, changes writable weather authority");
                invoke(world, "tickWeather");
                c.assertTrue(main.getRainTime() == 600 && main.getThunderTime() == 600 && main.getClearWeatherTime() == 0,
                        "logical native weather interpolation does not advance shared weather timers");
                invoke(world, "resetWeather");
                c.assertTrue(!main.isRaining() && !main.isThundering() && main.getRainTime() == 0 && main.getThunderTime() == 0,
                        "actual private sleep-reset callback clears the authoritative rain and thunder");

                server.getGameRules().get(GameRules.DO_TRADER_SPAWNING).set(true, server);
                field(trader, "spawnTimer", 1); field(trader, "spawnDelay", 2400); field(trader, "spawnChance", 50);
                trader.spawn(world, false, false);
                c.assertTrue(traderProperties.getWanderingTraderSpawnDelay() == 1200,
                        "actual native trader countdown updates logical persistent properties");
                c.assertTrue(main.getWanderingTraderSpawnDelay() == primaryDelay && main.getWanderingTraderSpawnChance() == primaryChance
                                && java.util.Objects.equals(main.getWanderingTraderId(), primaryId),
                        "logical native trader never advances hidden-primary trader persistence");
                c.assertTrue(loaded == world.getChunkManager().getLoadedChunkCount(), "native properties and timer checks load no terrain");
            } finally {
                try {
                    traderProperties.setWanderingTraderSpawnDelay(delay); traderProperties.setWanderingTraderSpawnChance(chance);
                    traderProperties.setWanderingTraderId(id); field(trader, "spawnTimer", timer);
                    field(trader, "spawnDelay", runtimeDelay); field(trader, "spawnChance", runtimeChance);
                } finally {
                    main.setTimeOfDay(day); main.setClearWeatherTime(clear); main.setRainTime(rain); main.setThunderTime(thunder);
                    main.setRaining(raining); main.setThundering(thundering);
                    server.getGameRules().get(GameRules.DO_TRADER_SPAWNING).set(traders, server);
                    server.getGameRules().get(GameRules.DO_DAYLIGHT_CYCLE).set(daylight, server);
                    server.getGameRules().get(GameRules.DO_WEATHER_CYCLE).set(weather, server);
                    for (int i = 0; i < gradients.length; i++) field(world, gradients[i], previousGradients[i]);
                }
            }
        })));
    }

    @SuppressWarnings("unchecked")
    private static List<Spawner> spawners(ServerWorld world) { return (List<Spawner>)field(world, "spawners"); }
    private static Object field(Object owner, String name) {
        try { var field = nativeField(owner.getClass(), name); field.setAccessible(true); return field.get(owner); }
        catch (ReflectiveOperationException failure) { throw new IllegalStateException("Cannot read native gameplay state " + name, failure); }
    }
    private static void field(Object owner, String name, Object value) {
        try { var field = nativeField(owner.getClass(), name); field.setAccessible(true); field.set(owner, value); }
        catch (ReflectiveOperationException failure) { throw new IllegalStateException("Cannot restore native gameplay state " + name, failure); }
    }
    private static java.lang.reflect.Field nativeField(Class<?> type, String name) throws NoSuchFieldException {
        for (Class<?> at = type; at != null; at = at.getSuperclass()) {
            try { return at.getDeclaredField(name); } catch (NoSuchFieldException ignored) { }
        }
        throw new NoSuchFieldException(name);
    }
    private static void invoke(ServerWorld world, String name) {
        try { var method = ServerWorld.class.getDeclaredMethod(name); method.setAccessible(true); method.invoke(world); }
        catch (ReflectiveOperationException failure) { throw new IllegalStateException("Cannot exercise native gameplay callback " + name, failure); }
    }
    private static RegistryKey<World> key(String path) { return RegistryKey.of(RegistryKeys.WORLD, new Identifier("unbound", path)); }
}
