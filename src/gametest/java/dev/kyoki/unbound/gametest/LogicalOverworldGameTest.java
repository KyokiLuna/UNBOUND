package dev.kyoki.unbound.gametest;

import static dev.kyoki.unbound.gametest.RebaseHarness.*;

import dev.kyoki.unbound.gameplay.LogicalOverworldGameplay;
import dev.kyoki.unbound.gameplay.LogicalSiegeAnchors;
import dev.kyoki.unbound.gameplay.GameplayAnchors;
import dev.kyoki.unbound.gameplay.LogicalTravel;
import dev.kyoki.unbound.gameplay.LogicalTravelCriteria;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.SpaceId;
import dev.kyoki.unbound.frame.FrameState;
import com.mojang.authlib.GameProfile;
import java.util.List;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.advancement.Advancement;
import net.minecraft.advancement.criterion.ChangedDimensionCriterion;
import net.minecraft.advancement.criterion.Criteria;
import net.minecraft.advancement.criterion.Criterion;
import net.minecraft.advancement.criterion.TravelCriterion;
import net.minecraft.entity.EntityType;
import net.minecraft.predicate.NumberRange;
import net.minecraft.predicate.BlockPredicate;
import net.minecraft.predicate.NbtPredicate;
import net.minecraft.predicate.StatePredicate;
import net.minecraft.predicate.entity.DistancePredicate;
import net.minecraft.predicate.entity.EntityPredicate;
import net.minecraft.predicate.entity.LootContextPredicate;
import net.minecraft.predicate.entity.LocationPredicate;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.network.ServerPlayNetworkHandler;
import net.minecraft.network.ClientConnection;
import net.minecraft.network.NetworkSide;
import net.minecraft.network.PacketCallbacks;
import net.minecraft.network.packet.Packet;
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
    public void exactLogicalTravelKeepsNativeCriteriaAndRejectsParkingDuplicates(TestContext c) {
        if (skip(c, "exactLogicalTravelKeepsNativeCriteriaAndRejectsParkingDuplicates", "single", "verify")) return;
        var server = c.getWorld().getServer(); var world = server.getWorld(key("overworld"));
        var player = new ServerPlayerEntity(server, server.getOverworld(), new GameProfile(UUID.randomUUID(), "travel_criteria"));
        new ServerPlayNetworkHandler(server, new ClientConnection(NetworkSide.SERVERBOUND) {
            @Override public void send(Packet<?> packet, PacketCallbacks callbacks) { }
        }, player);
        player.setServerWorld(world); player.refreshPositionAndAngles(0, 64, 0, 0, 0);
        var tracker = player.getAdvancementTracker(); var previous = GameplayAnchors.travel(player);
        int loaded = world.getChunkManager().getLoadedChunkCount();
        try {
            var huge = ExactInteger.parse("2^(10^100)");
            var far = FrameState.zero(new SpaceId(world.getRegistryKey().getValue().toString())).moved(huge, huge.negate(), huge);
            var start = far.capture(0, 64, 0); var end = far.capture(7000, 64, 0);
            var distance = DistancePredicate.horizontal(NumberRange.FloatRange.atLeast(7000));
            var bounded = FrameState.zero(start.space());
            for (var predicate : List.of(distance, DistancePredicate.horizontal(NumberRange.FloatRange.atMost(7000)),
                    DistancePredicate.absolute(NumberRange.FloatRange.between(12.999999, 13.000001)))) {
                for (double[] delta : new double[][]{{Math.nextDown(7000.0), 0, 0}, {7000, 0, 0}, {Math.nextUp(7000.0), 0, 0},
                        {6999.9998, 0, 0}, {6999.9997, 0, 0}, {7000.0002, 0, 0}, {-7000, 0, 0},
                        {3, 4, 12}, {Math.nextDown(3.0), -4, 12}, {3.0000002, 4.0000003, -12.0000001}}) {
                    boolean expected = predicate.test(0, 0, 0, delta[0], delta[1], delta[2]);
                    c.assertTrue(expected == LogicalTravelCriteria.distance(predicate, bounded.capture(0, 0, 0), bounded.capture(delta[0], delta[1], delta[2])),
                            "bounded actual native DistancePredicate float casts/squares match at signed rounding boundaries");
                    c.assertTrue(expected == LogicalTravelCriteria.distance(predicate, far.capture(0, 0, 0), far.capture(delta[0], delta[1], delta[2])),
                            "symbolic common offsets retain the same native local-distance predicate");
                }
            }
            var conditions = TravelCriterion.Conditions.netherTravel(distance);
            var advancement = trackedTravel(player, conditions, "exact_distance");
            LogicalTravelCriteria.trigger(Criteria.NETHER_TRAVEL, player, start, far.capture(6999, 64, 0));
            c.assertTrue(!tracker.getProgress(advancement).isDone(), "native tracked distance condition rejects a too-short symbolic journey");
            LogicalTravelCriteria.trigger(Criteria.NETHER_TRAVEL, player, start, end);
            c.assertTrue(tracker.getProgress(advancement).isDone(), "native tracked/granted criterion accepts exact7000 inclusive symbolic distance");
            var coordinate = LocationPredicate.Builder.create().dimension(World.OVERWORLD)
                    .x(NumberRange.FloatRange.atLeast(1e30)).build();
            var coordinateCondition = new TravelCriterion.Conditions(Criteria.NETHER_TRAVEL.getId(), LootContextPredicate.EMPTY, coordinate, distance);
            var coordinateAdvancement = trackedTravel(player, coordinateCondition, "exact_start");
            LogicalTravelCriteria.trigger(Criteria.NETHER_TRAVEL, player, start, end);
            c.assertTrue(tracker.getProgress(coordinateAdvancement).isDone(),
                    "pure exact source coordinates and semantic dimension predicates work outside the active window");
            var cowCondition = new TravelCriterion.Conditions(Criteria.NETHER_TRAVEL.getId(),
                    EntityPredicate.asLootContextPredicate(EntityPredicate.Builder.create().type(EntityType.COW).build()), LocationPredicate.ANY, distance);
            var cowAdvancement = trackedTravel(player, cowCondition, "native_player_predicate");
            LogicalTravelCriteria.trigger(Criteria.NETHER_TRAVEL, player, start, end);
            c.assertTrue(!tracker.getProgress(cowAdvancement).isDone(), "native player loot predicate still rejects a player who is not a cow");
            c.assertTrue(!LogicalTravelCriteria.location(LocationPredicate.biome(net.minecraft.world.biome.BiomeKeys.PLAINS), world, start),
                    "a remote geometry-dependent start predicate fails without substituting a reused local chunk");

            var changed = ChangedDimensionCriterion.Conditions.create();
            var changeAdvancement = Advancement.Builder.create().criterion("done", changed).build(new Identifier("unbound_test", "parking_" + UUID.randomUUID()));
            tracker.getProgress(changeAdvancement);
            Criteria.CHANGED_DIMENSION.beginTrackingCondition(tracker, new Criterion.ConditionsContainer<>(changed, changeAdvancement, "done"));
            GameplayAnchors.travel(player, new LogicalTravel.State(start, null));
            var limbo = server.getWorld(dev.kyoki.unbound.frame.RebaseEngine.LIMBO);
            player.setServerWorld(limbo); worldChanged(player, world);
            player.setServerWorld(world); worldChanged(player, limbo);
            c.assertTrue(!tracker.getProgress(changeAdvancement).isDone() && GameplayAnchors.travel(player).netherEntry().equals(start),
                    "actual native worldChanged parking legs neither award criteria nor clear exact logical entry");
            tracker.revokeCriterion(advancement, "done");
            var target = LogicalTravel.position(player);
            var source = FrameState.zero(new SpaceId("unbound:the_nether")).capture(0, 64, 0);
            var journey = new LogicalTravel.Journey(UUID.randomUUID(), source, target, null, null, start);
            LogicalTravel.apply(player, journey);
            c.assertTrue(tracker.getProgress(advancement).isDone() && tracker.getProgress(changeAdvancement).isDone()
                            && GameplayAnchors.travel(player).netherEntry() == null,
                    "one genuine completed Nether return grants native conditions and clears its exact entry");
            tracker.revokeCriterion(advancement, "done"); tracker.revokeCriterion(changeAdvancement, "done");
            LogicalTravel.apply(player, journey);
            c.assertTrue(!tracker.getProgress(advancement).isDone() && !tracker.getProgress(changeAdvancement).isDone(),
                    "duplicate completion of the same durable journey cannot publish either criterion again");
            var durable = LogicalTravel.pending(server, LogicalTravel.pending(server, journey));
            LogicalTravel.apply(player, durable, true);
            c.assertTrue(tracker.getProgress(advancement).isDone() && tracker.getProgress(changeAdvancement).isDone()
                            && GameplayAnchors.travel(player).netherEntry() == null && journey.id().equals(GameplayAnchors.travel(player).completed()),
                    "pending recovery restores an unsaved native award even if player NBT already saved completion and cleared entry");
            c.assertTrue(loaded == world.getChunkManager().getLoadedChunkCount(), "criterion evaluation admits no remote terrain");
        } finally {
            GameplayAnchors.travel(player, previous); tracker.clearCriteria(); player.setServerWorld(server.getOverworld());
        }
        c.complete();
    }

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
        var zeroContext = ((dev.kyoki.unbound.worldgen.LogicalChunkGenerator)logical.getChunkManager().getChunkGenerator())
                .context(FrameState.zero(state(logical).space()));
        c.assertTrue(!zeroContext.call(() -> zeroContext.withPhysicalY(() -> LocationPredicate.Builder.create()
                        .dimension(World.OVERWORLD).y(NumberRange.FloatRange.atLeast(100)).build().test(logical, 0, 64, 0))),
                "native location checks after dimension matching still apply in an explicitly captured origin chart");
        var before = state(logical);
        var frame = FrameState.zero(before.space()).moved(ExactInteger.ONE, ExactInteger.ONE.negate(), ExactInteger.ZERO).movedPages(1);
        var generator = (dev.kyoki.unbound.worldgen.LogicalChunkGenerator)logical.getChunkManager().getChunkGenerator();
        var context = generator.context(frame);
        var highTrade = LocationPredicate.y(NumberRange.FloatRange.atLeast(319));
        c.assertTrue(context.call(() -> context.withPhysicalY(() -> highTrade.test(logical, 5.5, 63, 7.25)))
                        && !context.call(() -> context.withPhysicalY(() -> highTrade.test(logical, 5.5, 62.999, 7.25))),
                "actual native Star Trader Y319 range sees captured+256 logical height and rejects318.999");
        c.assertTrue(context.call(() -> context.withCanonicalY(() -> highTrade.test(logical, 5.5, 319, 7.25)))
                        && !context.call(() -> context.withCanonicalY(() -> highTrade.test(logical, 5.5, 63, 7.25))),
                "already canonical source Y is never translated a second time");
        c.assertTrue(!context.call(() -> highTrade.test(server.getOverworld(), 5.5, 63, 7.25)),
                "native world ranges retain native coordinates even within another world's captured context");
        net.minecraft.util.math.BlockPos[] observed = new net.minecraft.util.math.BlockPos[1];
        var geometry = new BlockPredicate(null, null, StatePredicate.ANY, NbtPredicate.ANY) {
            @Override public boolean test(ServerWorld world, net.minecraft.util.math.BlockPos pos) {
                observed[0] = pos.toImmutable(); return super.test(world, pos);
            }
        };
        var physical = new net.minecraft.util.math.BlockPos(5, 63, 7);
        boolean expected = geometry.test(logical, physical); observed[0] = null;
        var withGeometry = LocationPredicate.Builder.create().dimension(World.OVERWORLD)
                .x(NumberRange.FloatRange.exactly(131077.5)).y(NumberRange.FloatRange.exactly(319))
                .z(NumberRange.FloatRange.exactly(-131064.75)).block(geometry).build();
        c.assertTrue(context.call(() -> context.withPhysicalY(() -> withGeometry.test(logical, 5.5, 63, 7.25))) == expected
                        && physical.equals(observed[0]),
                "native block predicate receives the original physical slot while XYZ ranges use exact logical coordinates");
        c.assertTrue(before.equals(state(logical)), "captured native predicate checks never mutate a live origin");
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
    private static Advancement trackedTravel(ServerPlayerEntity player, TravelCriterion.Conditions conditions, String name) {
        var advancement = Advancement.Builder.create().criterion("done", conditions)
                .build(new Identifier("unbound_test", name + "_" + UUID.randomUUID()));
        var tracker = player.getAdvancementTracker(); tracker.getProgress(advancement);
        Criteria.NETHER_TRAVEL.beginTrackingCondition(tracker, new Criterion.ConditionsContainer<>(conditions, advancement, "done"));
        return advancement;
    }
    private static void worldChanged(ServerPlayerEntity player, ServerWorld origin) {
        try { var method = ServerPlayerEntity.class.getDeclaredMethod("worldChanged", ServerWorld.class); method.setAccessible(true); method.invoke(player, origin); }
        catch (ReflectiveOperationException failure) { throw new IllegalStateException("Cannot exercise native parking callback", failure); }
    }
}
