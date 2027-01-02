package dev.kyoki.unbound.gametest;

import static dev.kyoki.unbound.gametest.RebaseHarness.*;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.kyoki.unbound.frame.AtomicFiles;
import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.frame.PhysicalCache;
import dev.kyoki.unbound.frame.RebaseEngine;
import dev.kyoki.unbound.gameplay.GameplayAddresses;
import dev.kyoki.unbound.gameplay.PlayerPositionAuthority;
import dev.kyoki.unbound.gameplay.TeleportService;
import dev.kyoki.unbound.gameplay.TravelChunkRequests;
import dev.kyoki.unbound.pager.mc.CanonicalIoAccess;
import dev.kyoki.unbound.pager.mc.UnboundStorage;
import dev.kyoki.unbound.spatial.ExactDecimal;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.FrameConstants;
import dev.kyoki.unbound.spatial.GameplayPosition;
import dev.kyoki.unbound.spatial.PhysicalPosition;
import dev.kyoki.unbound.spatial.SimulationOrigin;
import dev.kyoki.unbound.spatial.SkyIslands;
import dev.kyoki.unbound.worldgen.ExtensionInventory;
import java.io.IOException;
import java.math.BigInteger;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Blocks;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.SpawnGroup;
import net.minecraft.entity.mob.ZombieEntity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.server.world.ChunkTicketType;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.Difficulty;
import net.minecraft.world.GameMode;
import net.minecraft.world.LightType;
import net.minecraft.world.SpawnHelper;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.WorldChunk;
import net.minecraft.world.storage.VersionedChunkStorage;

/** Small native FULL slices for the expanded vertical terrain policy. */
public class VerticalTerrainGameTest implements FabricGameTest {
    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void genDeepOverworldFull(TestContext c) {
        if (skip(c, "genDeepOverworldFull", "single", "verify")) return;
        full(c, "overworld", BigInteger.TEN.pow(30).negate(), true);
    }
    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void genUpperNetherFull(TestContext c) {
        if (skip(c, "genUpperNetherFull", "single", "verify")) return;
        full(c, "nether", BigInteger.TEN.pow(30), true);
    }
    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void genAmplifiedUpperFull(TestContext c) {
        if (skip(c, "genAmplifiedUpperFull", "single", "verify")) return;
        full(c, "amplified", BigInteger.TEN.pow(30), true);
    }
    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void genDefaultUpperFull(TestContext c) {
        if (skip(c, "genDefaultUpperFull", "single", "verify")) return;
        full(c, "normal", BigInteger.TEN.pow(30), true);
    }
    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void genEndVerticalVoidFull(TestContext c) {
        if (skip(c, "genEndVerticalVoidFull", "single", "verify")) return;
        full(c, "end", BigInteger.TEN.pow(30).negate(), false);
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void genAmplifiedUpperNativeMobSpawns(TestContext c) {
        if (skip(c, "genAmplifiedUpperNativeMobSpawns", "single", "verify")) return;
        ServerWorld world = GenerationGameTest.world(c, GenerationGameTest.key("testskymobspawns"));
        var selected = new java.util.concurrent.atomic.AtomicReference<CompletableFuture<RebaseEngine.Result>>();
        run(c, List.of(
                once(() -> {
                    calm(world.getServer());
                    selected.set(engine(world).requestUnoccupied(world, state(world).moved(ExactInteger.ZERO, ExactInteger.ZERO, ExactInteger.ONE)));
                }),
                until(() -> selected.get().isDone()),
                once(() -> {
                    c.assertTrue(selected.get().join().ok(), "native world selects a window around logical Y2048");
                    var generator = (dev.kyoki.unbound.worldgen.LogicalChunkGenerator)world.getChunkManager().getChunkGenerator();
                    var frame = state(world);
                    var surface = islandSurface(generator, frame, -704, 680, SkyIslands.Biome.FOREST);
                    var pos = new ChunkPos(surface);
                    GenerationGameTest.generated(world, pos.x, pos.z);
                    var chunk = world.getChunk(pos.x, pos.z);
                    c.assertTrue(chunk.getBlockState(surface).isOf(Blocks.GRASS_BLOCK), "native upper grass supports the selected fixture");
                    var observer = player(world.getServer(), world, "sky-mob-spawn", surface.getX() + 56,
                            surface.getY() + 4, surface.getZ() + 0.5);
                    observer.setNoGravity(true);
                    var primary = world.getServer().getOverworld();
                    long previousTime = primary.getTimeOfDay();
                    try {
                        primary.setTimeOfDay(6000);
                        world.calculateAmbientDarkness();
                        assertNativeSpawn(c, world, chunk, net.minecraft.entity.SpawnGroup.CREATURE, surface.getY());
                        primary.setTimeOfDay(18000);
                        world.calculateAmbientDarkness();
                        assertNightSpawns(c, world, chunk, surface.getY());

                        var fungal = islandSurface(generator, frame, -704, 680, SkyIslands.Biome.MUSHROOM_FIELDS);
                        var fungalColumn = new ChunkPos(fungal);
                        GenerationGameTest.generated(world, fungalColumn.x, fungalColumn.z);
                        var fungalChunk = world.getChunk(fungalColumn.x, fungalColumn.z);
                        c.assertTrue(fungalChunk.getBlockState(fungal).isOf(Blocks.MYCELIUM), "upper fungus biome supplies native mycelium");
                        observer.teleport(world, fungal.getX() + 56, fungal.getY() + 4, fungal.getZ() + 0.5, 0, 0);
                        primary.setTimeOfDay(6000);
                        world.calculateAmbientDarkness();
                        var mushrooms = assertNativeSpawn(c, world, fungalChunk, net.minecraft.entity.SpawnGroup.CREATURE, fungal.getY());
                        c.assertTrue(mushrooms.stream().allMatch(entity -> entity == net.minecraft.entity.EntityType.MOOSHROOM),
                                "a native sky mushroom field admits mooshrooms");
                    } finally {
                        primary.setTimeOfDay(previousTime);
                        world.calculateAmbientDarkness();
                        disconnect(world.getServer(), observer);
                    }
                })));
    }

    private static final ChunkTicketType<ChunkPos> SKY_BEHAVIOR_TICKET =
            ChunkTicketType.create("unbound_test_sky_behavior", java.util.Comparator.comparingLong(ChunkPos::toLong));

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void d35AmplifiedSkyIslandBehavior(TestContext c) {
        if (skip(c, "d35AmplifiedSkyIslandBehavior", "single", "write", "verify")) return;
        skyIslandBehavior(c, "d35_amplified_sky");
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void d35NormalSkyIslandBehavior(TestContext c) {
        if (skip(c, "d35NormalSkyIslandBehavior", "single", "write", "verify")) return;
        skyIslandBehavior(c, "d35_normal_sky");
    }

    private static void skyIslandBehavior(TestContext c, String dimension) {
        ServerWorld world = GenerationGameTest.world(c, GenerationGameTest.key(dimension));
        String playerName = dimension.equals("d35_normal_sky") ? "SkyD35Normal" : "SkyD35Amp";
        Path dimensionDir = RebaseEngine.dimensionDir(world.getServer(), world.getRegistryKey());
        Path marker = dimensionDir.resolve("unbound-d35-island.json");
        if (phase().equals("verify")) {
            reopenSkyIsland(c, world, dimensionDir, marker, playerName);
            return;
        }

        var server = world.getServer();
        var manager = server.getPlayerManager();
        var primary = server.getOverworld();
        var selected = new AtomicReference<CompletableFuture<RebaseEngine.Result>>();
        var resident = new AtomicReference<CompletableFuture<Chunk>>();
        var stored = new AtomicReference<CompletableFuture<Optional<NbtCompound>>>();
        BlockPos[] sample = new BlockPos[1];
        IslandProbes[] probes = new IslandProbes[1];
        ChunkPos[] ticket = new ChunkPos[1];
        ServerPlayerEntity[] observer = new ServerPlayerEntity[1];
        ZombieEntity[] zombie = new ZombieEntity[1];
        long[] previousTime = new long[1], chaseStart = new long[1];
        Difficulty[] previousDifficulty = new Difficulty[1];
        int[] previousDistances = new int[2];
        double[] startX = new double[1];
        boolean[] sawPath = new boolean[1];

        Runnable release = () -> {
            if (zombie[0] != null) zombie[0].discard();
            if (observer[0] != null && server.getPlayerManager().getPlayer(observer[0].getUuid()) == observer[0])
                disconnect(server, observer[0]);
            if (ticket[0] != null) world.getChunkManager().removeTicket(SKY_BEHAVIOR_TICKET, ticket[0], 2, ticket[0]);
            if (previousDifficulty[0] != null) {
                primary.setTimeOfDay(previousTime[0]);
                world.calculateAmbientDarkness();
                server.setDifficulty(previousDifficulty[0], true);
            }
            if (previousDistances[0] != 0) {
                manager.setViewDistance(previousDistances[0]);
                manager.setSimulationDistance(previousDistances[1]);
            }
        };

        List<Step> steps = List.of(
                once(() -> {
                    calm(server);
                    previousDistances[0] = manager.getViewDistance();
                    previousDistances[1] = manager.getSimulationDistance();
                    manager.setViewDistance(2);
                    manager.setSimulationDistance(2);
                    var current = state(world);
                    selected.set(engine(world).requestUnoccupied(world, new FrameState(current.origin(), ExactInteger.ONE)));
                }),
                until(() -> selected.get().isDone()),
                once(() -> {
                    c.assertTrue(selected.get().join().ok(), "select the logical Y2048 island window");
                    var generator = (dev.kyoki.unbound.worldgen.LogicalChunkGenerator)world.getChunkManager().getChunkGenerator();
                    sample[0] = islandSurface(generator, state(world), world.getBottomY() + 128,
                            world.getTopY() - 64, SkyIslands.Biome.FOREST);
                    var column = new ChunkPos(sample[0]);
                    c.assertTrue(world.getChunkManager().getWorldChunk(column.x, column.z) == null,
                            "island test starts with a nonresident column");
                    stored.set(world.getChunkManager().threadedAnvilChunkStorage.getNbt(column));
                }),
                until(() -> stored.get().isDone()),
                once(() -> {
                    c.assertTrue(stored.get().join().isEmpty(), "island test starts without a saved column");
                    ticket[0] = new ChunkPos(sample[0]);
                    world.getChunkManager().addTicket(SKY_BEHAVIOR_TICKET, ticket[0], 2, ticket[0]);
                    resident.set(TravelChunkRequests.full(world, ticket[0]));
                }),
                until(() -> resident.get().isDone()),
                once(() -> {
                    var chunk = (WorldChunk)resident.get().join();
                    var at = chunk.getPos();
                    c.assertTrue(chunk.getStatus() == ChunkStatus.FULL && chunk.isLightOn(),
                            "fresh native FULL island and its lighting are installed");
                    c.assertTrue(chunk.getBlockState(sample[0]).isOf(Blocks.GRASS_BLOCK), "generated surface has live grass");
                    var underside = islandUnderside(world, sample[0]);
                    c.assertTrue(world.getLightLevel(LightType.SKY, underside) < 15,
                            "actual generated opaque island terrain casts an underside shadow at " + underside);

                    var ground = openIslandGround(world, sample[0]);
                    probes[0] = new IslandProbes(underside, ground.up(7), ground.up(6).north(3));
                    assertOpenSky(c, world, probes[0]);
                    editSky(world, probes[0], true);
                    assertEditedSky(c, world, probes[0]);
                    editSky(world, probes[0], false);
                    assertOpenSky(c, world, probes[0]);

                    previousTime[0] = primary.getTimeOfDay();
                    previousDifficulty[0] = server.getSaveProperties().getDifficulty();
                    server.setDifficulty(Difficulty.NORMAL, true);
                    primary.setTimeOfDay(18000);
                    world.calculateAmbientDarkness();
                    var feet = ground.up();
                    observer[0] = player(server, world, playerName,
                            ground.getX() + 56.5, feet.getY() + 3.0,
                            ground.getZ() + 0.5);
                    observer[0].changeGameMode(GameMode.SURVIVAL);
                    observer[0].setNoGravity(true);
                    c.assertTrue(!observer[0].isSpectator() && !observer[0].isCreative(), "native target is a survival player");
                    for (int attempt = 0; attempt < 1024 && zombie[0] == null; attempt++) {
                        SpawnHelper.spawnEntitiesInChunk(SpawnGroup.MONSTER, world, chunk, feet,
                                (type, pos, owner) -> zombie[0] == null && type == EntityType.ZOMBIE && pos.equals(feet),
                                (mob, owner) -> zombie[0] = (ZombieEntity)mob);
                    }
                    c.assertTrue(zombie[0] != null && world.getEntity(zombie[0].getUuid()) == zombie[0],
                            "native SpawnHelper inserts a zombie onto untouched island footing");

                    // Only prepare the lane the observer will use. The zombie's footing and original pose stay native.
                    for (int x = 1; x <= 6; x++) for (int z = -1; z <= 1; z++) {
                        var lane = ground.add(x, 0, z);
                        world.setBlockState(lane, Blocks.STONE.getDefaultState());
                        for (int y = 1; y <= 3; y++) world.setBlockState(lane.up(y), Blocks.AIR.getDefaultState());
                    }
                    observer[0].teleport(world, ground.getX() + 6.5, feet.getY(), ground.getZ() + 0.5, 0, 0);
                    observer[0].setNoGravity(false);
                    startX[0] = zombie[0].getX();
                    chaseStart[0] = c.getTick();
                }),
                () -> {
                    boolean hasTarget = zombie[0].getTarget() == observer[0];
                    sawPath[0] |= hasTarget && zombie[0].getNavigation().isFollowingPath();
                    boolean progressed = zombie[0].getX() > startX[0] + 1;
                    c.assertTrue(zombie[0].isAlive() && c.getTick() - chaseStart[0] < 200,
                            "the retained native spawn must acquire a survival target and advance along a native path");
                    return hasTarget && sawPath[0] && progressed;
                },
                () -> {
                    if (phase().equals("write")) {
                        zombie[0].discard();
                        saveSkyIsland(c, world, dimensionDir, marker, observer[0], probes[0]);
                    }
                    System.out.println("UNBOUND_D35_SKY_BEHAVIOR:" + dimension
                            + " native terrain shadow, roof removal, block light, zombie targeting and path");
                    release.run();
                    return true;
                });
        run(c, steps.stream().<Step>map(step -> () -> {
            try { return step.run(); }
            catch (Exception | Error failure) {
                try { release.run(); }
                catch (RuntimeException | Error cleanup) { failure.addSuppressed(cleanup); }
                throw failure;
            }
        }).toList());
    }

    private record IslandProbes(BlockPos underneath, BlockPos roof, BlockPos lamp) {
        BlockPos sky() { return roof.down(); }
        ChunkPos chunk() { return new ChunkPos(roof); }
    }

    private static void editSky(ServerWorld world, IslandProbes probes, boolean place) {
        world.setBlockState(probes.roof(), (place ? Blocks.STONE : Blocks.AIR).getDefaultState());
        world.setBlockState(probes.lamp(), (place ? Blocks.GLOWSTONE : Blocks.AIR).getDefaultState());
        var chunk = probes.chunk();
        GenerationLightBarrier.awaitNeighborhood(world, chunk.x, chunk.z);
    }

    private static void assertEditedSky(TestContext c, ServerWorld world, IslandProbes probes) {
        c.assertTrue(world.getBlockState(probes.roof()).isOf(Blocks.STONE)
                        && world.getBlockState(probes.lamp()).isOf(Blocks.GLOWSTONE),
                "the fixture contains the actual roof and emitter blocks");
        c.assertTrue(world.getLightLevel(LightType.SKY, probes.sky()) < 15, "the built roof casts a native sky shadow");
        c.assertTrue(world.getLightLevel(LightType.BLOCK, probes.lamp()) == 15
                        && world.getLightLevel(LightType.BLOCK, probes.lamp().east()) == 14,
                "the native light engine propagates glowstone emission");
    }

    private static void assertOpenSky(TestContext c, ServerWorld world, IslandProbes probes) {
        c.assertTrue(world.isAir(probes.roof()) && world.isAir(probes.lamp())
                        && world.getLightLevel(LightType.SKY, probes.sky()) == 15
                        && world.getLightLevel(LightType.BLOCK, probes.lamp().east()) == 0,
                "open air has direct sky 15 and zero block emission at the fixture probes");
    }

    private static void saveSkyIsland(TestContext c, ServerWorld world, Path dimensionDir, Path marker,
                                      ServerPlayerEntity player, IslandProbes probes) throws IOException {
        editSky(world, probes, true);
        assertEditedSky(c, world, probes);
        var frame = state(world);
        var lane = probes.sky().down(5).east(6);
        var nativeStand = frame.capture(lane.getX() + .5, lane.getY(), lane.getZ() + .5);
        var expected = nativeStand.offset(new PhysicalPosition(0x1p-53, 0, 0));
        var physical = frame.project(expected);
        c.assertTrue(!nativeStand.equals(expected) && frame.project(nativeStand).equals(physical),
                "native player coordinates alone cannot represent the saved exact X");
        player.teleport(world, physical.x(), physical.y(), physical.z(), 0, 0);
        player.setNoGravity(true);
        player.setVelocity(Vec3d.ZERO);
        PlayerPositionAuthority.bind(player, frame, expected);
        TeleportService.persistPlayer(player, expected);

        world.save(null, true, false);
        ((PhysicalCache)world).unbound$flushPhysical();
        world.getChunkManager().threadedAnvilChunkStorage.completeAll();

        var expectedPosition = new JsonObject();
        expectedPosition.addProperty("dimension", expected.space().value());
        expectedPosition.addProperty("x", ExactDecimal.of(expected.x().absoluteBlock()).add(expected.x().fraction()).toPlainString());
        expectedPosition.addProperty("y", ExactDecimal.of(expected.y().absoluteBlock()).add(expected.y().fraction()).toPlainString());
        expectedPosition.addProperty("z", ExactDecimal.of(expected.z().absoluteBlock()).add(expected.z().fraction()).toPlainString());
        var fixture = new JsonObject();
        fixture.addProperty("writer", ProcessHandle.current().pid());
        fixture.addProperty("frame", frame.toJson(dimensionDir));
        fixture.addProperty("player", player.getUuidAsString());
        fixture.add("position", expectedPosition);
        // These are small physical fixture coordinates in the saved frame, not logical coordinates.
        fixture.addProperty("underneath", probes.underneath().asLong());
        fixture.addProperty("roof", probes.roof().asLong());
        fixture.addProperty("lamp", probes.lamp().asLong());
        fixture.addProperty("terrainSky", world.getLightLevel(LightType.SKY, probes.underneath()));
        fixture.addProperty("roofSky", world.getLightLevel(LightType.SKY, probes.sky()));
        AtomicFiles.write(marker, fixture.toString());
    }

    private static void reopenSkyIsland(TestContext c, ServerWorld world, Path dimensionDir, Path marker, String playerName) {
        var server = world.getServer();
        var manager = server.getPlayerManager();
        ServerPlayerEntity[] player = new ServerPlayerEntity[1];
        ChunkPos[] ticket = new ChunkPos[1];
        FrameState[] writerFrame = new FrameState[1];
        IslandProbes[] probes = new IslandProbes[1];
        GameplayPosition[] expected = new GameplayPosition[1];
        JsonObject[] fixture = new JsonObject[1];
        var savedColumn = new AtomicReference<CompletableFuture<UnboundStorage.WindowRead>>();
        var loaded = new AtomicReference<CompletableFuture<Chunk>>();
        int[] distances = new int[2], joinedTicks = {0};

        Runnable release = () -> {
            if (ticket[0] != null) world.getChunkManager().removeTicket(SKY_BEHAVIOR_TICKET, ticket[0], 0, ticket[0]);
            if (player[0] != null && manager.getPlayer(player[0].getUuid()) == player[0]) disconnect(server, player[0]);
            if (distances[0] != 0) {
                manager.setViewDistance(distances[0]);
                manager.setSimulationDistance(distances[1]);
            }
        };

        List<Step> steps = List.of(
                () -> {
                    calm(server);
                    distances[0] = manager.getViewDistance();
                    distances[1] = manager.getSimulationDistance();
                    manager.setViewDistance(2);
                    manager.setSimulationDistance(2);
                    fixture[0] = JsonParser.parseString(AtomicFiles.read(marker)).getAsJsonObject();
                    c.assertTrue(fixture[0].get("writer").getAsLong() != ProcessHandle.current().pid(),
                            "saved island verification runs in a different JVM");
                    writerFrame[0] = FrameState.fromJson(fixture[0].get("frame").getAsString(), dimensionDir);
                    c.assertTrue(state(world).equals(writerFrame[0]), "the writer's exact island frame survives restart");
                    expected[0] = GameplayAddresses.decode(fixture[0].getAsJsonObject("position"));
                    probes[0] = new IslandProbes(BlockPos.fromLong(fixture[0].get("underneath").getAsLong()),
                            BlockPos.fromLong(fixture[0].get("roof").getAsLong()),
                            BlockPos.fromLong(fixture[0].get("lamp").getAsLong()));
                    var chunk = probes[0].chunk();
                    c.assertTrue(world.getChunkManager().getWorldChunk(chunk.x, chunk.z) == null,
                            "saved edited island starts nonresident in the new JVM");
                    var storage = (VersionedChunkStorage)(Object)world.getChunkManager().threadedAnvilChunkStorage;
                    var io = (CanonicalIoAccess)(Object)storage.worker;
                    savedColumn.set(io.unbound$inspectCaptured(writerFrame[0], chunk));
                    return true;
                },
                until(() -> savedColumn.get().isDone()),
                once(() -> {
                    c.assertTrue(savedColumn.get().join().anyStored(), "the edited island has saved canonical data");
                    player[0] = connect(server, world, playerName);
                    c.assertTrue(player[0].getUuidAsString().equals(fixture[0].get("player").getAsString()),
                            "rejoin loads the same saved native player UUID");
                }),
                () -> {
                    c.assertTrue(!engine(world).busy(world) && !TeleportService.hasPending(player[0]),
                            "the valid native login pose does not start a window or travel transaction");
                    java.util.function.BooleanSupplier arrived = () -> player[0].getServerWorld() == world
                            && TeleportService.position(player[0]).equals(expected[0]);
                    if (arrived.getAsBoolean()) return true;
                    c.assertTrue(++joinedTicks[0] < 1800, "native login must restore the exact saved island address");
                    DimensionTicketProbe.pumpNativeTick(world, arrived);
                    return arrived.getAsBoolean();
                },
                once(() -> {
                    var now = state(world);
                    c.assertTrue(now.equals(writerFrame[0]),
                            "native login reuses its valid saved frame without recentering around this island");
                    ticket[0] = probes[0].chunk();
                    world.getChunkManager().addTicket(SKY_BEHAVIOR_TICKET, ticket[0], 0, ticket[0]);
                    loaded.set(TravelChunkRequests.full(world, ticket[0]));
                }),
                until(() -> loaded.get().isDone()),
                once(() -> {
                    var chunk = loaded.get().join();
                    c.assertTrue(chunk.getStatus() == ChunkStatus.FULL && chunk.isLightOn(),
                            "the rejoined player sees a complete native FULL island column");
                    GenerationLightBarrier.awaitNeighborhood(world, ticket[0].x, ticket[0].z);
                    assertEditedSky(c, world, probes[0]);
                    c.assertTrue(world.isAir(probes[0].underneath())
                                    && world.getBlockState(probes[0].underneath().up()).getOpacity(world, probes[0].underneath().up()) >= 15
                                    && world.getLightLevel(LightType.SKY, probes[0].underneath()) == fixture[0].get("terrainSky").getAsInt()
                                    && world.getLightLevel(LightType.SKY, probes[0].sky()) == fixture[0].get("roofSky").getAsInt(),
                            "native terrain and constructed shadows keep their exact saved light after rejoin");
                    editSky(world, probes[0], false);
                    assertOpenSky(c, world, probes[0]);
                    c.assertTrue(TeleportService.position(player[0]).equals(expected[0]),
                            "clearing reopened lighting edits preserves the restored player's exact position");
                    System.out.println("UNBOUND_D35_SKY_REOPEN:" + world.getRegistryKey().getValue()
                            + " native player position, roof, emitter and light verified in a second JVM");
                    release.run();
                }));
        run(c, steps.stream().<Step>map(step -> () -> {
            try { return step.run(); }
            catch (Exception | Error failure) {
                try { release.run(); }
                catch (RuntimeException | Error cleanup) { failure.addSuppressed(cleanup); }
                throw failure;
            }
        }).toList());
    }

    /** Select the air just under actual loaded island geometry before making any edits. */
    private static BlockPos islandUnderside(ServerWorld world, BlockPos surface) {
        for (int y = -90; y <= -12; y++) for (int z = -3; z <= 3; z++) for (int x = -3; x <= 3; x++) {
            var air = surface.add(x, y, z);
            var roof = air.up();
            if (world.isAir(air) && world.isAir(air.down()) && world.isAir(air.down(4))
                    && world.getBlockState(roof).getOpacity(world, roof) >= 15) return air;
        }
        throw new AssertionError("Selected island chunk has no real opaque underside above a clear probe");
    }

    private static BlockPos openIslandGround(ServerWorld world, BlockPos surface) {
        var column = new ChunkPos(surface);
        for (int y = surface.getY() - 8; y <= surface.getY() + 8; y++)
            for (int z = 4; z <= 11; z++) for (int x = 4; x <= 8; x++) {
                var ground = column.getBlockPos(x, y, z);
                var lamp = ground.up(6).north(3);
                if (world.getBlockState(ground).isOf(Blocks.GRASS_BLOCK)
                        && world.isAir(ground.up()) && world.isAir(ground.up(2))
                        && world.isAir(ground.up(6)) && world.isAir(ground.up(7))
                        && world.isAir(lamp) && world.isAir(lamp.east())
                        && world.getLightLevel(LightType.SKY, ground.up(6)) == 15) return ground;
            }
        throw new AssertionError("Selected island chunk has no open generated grass for the smoke fixture");
    }

    private static BlockPos islandSurface(dev.kyoki.unbound.worldgen.LogicalChunkGenerator generator, FrameState frame,
            int bottom, int top, SkyIslands.Biome biome) {
        var origin = new SimulationOrigin(new dev.kyoki.unbound.spatial.SpaceId(generator.logicalDimension().toString()),
                frame.origin().sectorX(), frame.origin().sectorZ());
        var islands = SkyIslands.map(generator.worldSeed(), origin, frame.verticalOrigin(), 0, 0, 0);
        for (int y = islands.groupBottom(bottom); y < top; y += SkyIslands.CELL_BLOCKS) {
            for (int z = 24; z < 8192; z += 64) for (int x = 24; x < 8192; x += 64) {
                var column = islands.column(x, y, z);
                if (column.surface() >= bottom && column.surface() < top && column.surface() - column.bottom() > 24
                        && column.biome() == biome) {
                    return new BlockPos(x, column.surface(), z);
                }
            }
        }
        throw new AssertionError("Fixture requires substantial sky terrain for " + biome);
    }

    // This disposable dimension is private to this test. Vanilla selects a random
    // height, pack and light threshold. Even at midnight a valid island can have
    // no admission in one sequence. Replay the full control set from 650fc25.
    private static void assertNightSpawns(TestContext c, ServerWorld world, WorldChunk chunk, int surfaceY) {
        int[] firstAdmission = {
                0, 0, 348, 317, 680, 128, 169, 372, 407, 937, 328, 0, 438, 31, 224, 74,
                95, 0, 999, 213, 28, 70, 157, 0, 236, 533, 0, 219, 331, 525, 245, 100
        };
        for (int seed = 0; seed < firstAdmission.length; seed++) {
            var types = nativeSpawns(c, world, chunk, SpawnGroup.MONSTER, surfaceY, seed, firstAdmission[seed]);
            if (firstAdmission[seed] != 0)
                c.assertTrue(!types.isEmpty(), "native monster admission lost for seed " + seed);
        }
    }

    private static List<net.minecraft.entity.EntityType<?>> assertNativeSpawn(TestContext c, ServerWorld world, net.minecraft.world.chunk.WorldChunk chunk,
            net.minecraft.entity.SpawnGroup group, int surfaceY) {
        var types = nativeSpawns(c, world, chunk, group, surfaceY, world.getSeed(), -1);
        c.assertTrue(!types.isEmpty(), "native " + group + " spawning admits a mob around the high island");
        return types;
    }

    private static List<EntityType<?>> nativeSpawns(TestContext c, ServerWorld world, WorldChunk chunk,
            SpawnGroup group, int surfaceY, long seed, int expectedAttempt) {
        world.random.setSeed(seed);
        var admitted = new java.util.ArrayList<net.minecraft.entity.mob.MobEntity>();
        int attempt = 0;
        for (; attempt < 1024 && admitted.isEmpty(); attempt++) {
            net.minecraft.world.SpawnHelper.spawnEntitiesInChunk(group, world, chunk, (type, at, owner) -> true,
                    (mob, owner) -> admitted.add(mob));
        }
        int first = admitted.isEmpty() ? 0 : attempt;
        System.out.println("UNBOUND_SKY_ISLAND_TRIAL:" + group + " seed=" + seed + " first=" + first);
        if (expectedAttempt >= 0)
            c.assertTrue(first == expectedAttempt, "native " + group + " seed " + seed
                    + " expected first admission " + expectedAttempt + ", got " + first);
        for (var mob : admitted) {
            c.assertTrue(world.getEntity(mob.getUuid()) == mob && mob.getType().getSpawnGroup() == group
                            && Math.abs(mob.getY() - surfaceY) < 128,
                    "natural spawn is a real world member in the same altitude neighborhood");
            mob.discard();
        }
        var types = admitted.stream().<net.minecraft.entity.EntityType<?>>map(net.minecraft.entity.Entity::getType).toList();
        System.out.println("UNBOUND_SKY_ISLAND_SPAWN:" + group + "=" + types);
        return types;
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void genSymbolicMagnitudeFull(TestContext c) {
        if (skip(c, "genSymbolicMagnitudeFull", "single", "verify")) return;
        ServerWorld a = GenerationGameTest.world(c, GenerationGameTest.key("testverticaloverworlda"));
        ServerWorld b = GenerationGameTest.world(c, GenerationGameTest.key("testverticaloverworldb"));
        var far = ExactInteger.parse("2^(10^100)");
        var targetA = new FrameState(new SimulationOrigin(state(a).space(), far, far.negate()), ExactInteger.ZERO);
        var targetB = new FrameState(new SimulationOrigin(state(b).space(), far.add(ExactInteger.ONE), far.negate().subtract(ExactInteger.ONE)), ExactInteger.ZERO);
        int ax = 13, az = 17, bx = ax - FrameConstants.SECTOR_CHUNKS, bz = az + FrameConstants.SECTOR_CHUNKS;
        var cellA = new ChunkPos(ax, az); var cellB = new ChunkPos(bx, bz);
        // Native radius zero is nonexpiring FULL33, preserving entity-load residency without simulation ticks.
        ChunkTicketType<ChunkPos> residency = ChunkTicketType.create("unbound_symbolic_generation_fixture", java.util.Comparator.comparingLong(ChunkPos::toLong));
        boolean[] retained = {false, false};
        Runnable release = () -> {
            try {
                if (retained[0]) { a.getChunkManager().removeTicket(residency, cellA, 0, cellA); retained[0] = false; }
            } finally {
                if (retained[1]) { b.getChunkManager().removeTicket(residency, cellB, 0, cellB); retained[1] = false; }
            }
        };
        CompletableFuture<RebaseEngine.Result>[] move = new CompletableFuture[2];
        CompletableFuture<java.util.Optional<NbtCompound>>[] previous = new CompletableFuture[2];
        NbtCompound[] snapshots = new NbtCompound[2];
        long[] waitingSince = {0};
        List<Step> steps = List.of(
                once(() -> {
                    calm(a.getServer());
                    move[0] = engine(a).requestUnoccupied(a, targetA);
                    move[1] = engine(b).requestUnoccupied(b, targetB);
                }),
                until(() -> move[0].isDone() && move[1].isDone()),
                once(() -> {
                    c.assertTrue(move[0].join().ok() && move[1].join().ok(), "journaled symbolic frame selection succeeds");
                    c.assertTrue(state(a).equals(targetA) && state(b).equals(targetB), "both exact symbolic frames are actually committed");
                    c.assertTrue(a.getChunkManager().getWorldChunk(ax, az) == null && b.getChunkManager().getWorldChunk(bx, bz) == null,
                            "symbolic target chunks are not already resident");
                    previous[0] = a.getChunkManager().threadedAnvilChunkStorage.getNbt(cellA);
                    previous[1] = b.getChunkManager().threadedAnvilChunkStorage.getNbt(cellB);
                }),
                until(() -> previous[0].isDone() && previous[1].isDone()),
                once(() -> {
                    c.assertTrue(previous[0].join().isEmpty() && previous[1].join().isEmpty(), "both actual logical chunk routes are absent before fresh generation");
                    a.getChunkManager().addTicket(residency, cellA, 0, cellA); retained[0] = true;
                    b.getChunkManager().addTicket(residency, cellB, 0, cellB); retained[1] = true;
                    snapshots[0] = GenerationGameTest.generated(a, ax, az);
                    snapshots[1] = GenerationGameTest.generated(b, bx, bz);
                    c.assertTrue(a.getChunk(ax, az).isLightOn() && b.getChunk(bx, bz).isLightOn(), "both native symbolic FULL chunks completed lighting");
                    GenerationGameTest.compare(c, snapshots[0], snapshots[1], "symbolic 2^(10^100) native FULL frame pair");
                    waitingSince[0] = System.nanoTime();
                }),
                () -> {
                    boolean readyA = GenerationGameTest.entitiesReady(a, ax, az);
                    boolean readyB = GenerationGameTest.entitiesReady(b, bx, bz);
                    if (readyA && readyB) return true;
                    if (System.nanoTime() - waitingSince[0] >= java.util.concurrent.TimeUnit.SECONDS.toNanos(120)) {
                        DimensionTicketProbe.captureTarget(a, "symbolic-full-entities-timeout-a", cellA, null);
                        DimensionTicketProbe.captureTarget(b, "symbolic-full-entities-timeout-b", cellB, null);
                        throw new IllegalStateException("Native symbolic FULL pair did not finish entity loading; holder/entity evidence retained");
                    }
                    return false;
                },
                once(() -> {
                    GenerationGameTest.compareEntities(c, GeneratedEntitySnapshot.capture(a, ax, az), GeneratedEntitySnapshot.capture(b, bx, bz),
                            "symbolic 2^(10^100) native generated entities");
                    release.run();
                    System.out.println("UNBOUND_SYMBOLIC_FULL:2^(10^100) native chunk and generated-entity snapshots match");
                }));
        run(c, steps.stream().<Step>map(step -> () -> {
            try { return step.run(); }
            catch (Exception | Error failure) {
                try { release.run(); } catch (RuntimeException | Error cleanup) { failure.addSuppressed(cleanup); }
                throw failure;
            }
        }).toList());
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void endBreakableFountainLifecycle(TestContext c) {
        if (skip(c, "endBreakableFountainLifecycle", "single", "verify")) return;
        var world = GenerationGameTest.world(c, GenerationGameTest.key("testverticalarena"));
        // findEndPortal can synchronously load a 17x17 area before TestServer next ticks.
        // Require the real idle unloads both before and after this burst.
        run(c, List.of(AllDimensionsGameTest.retireFixture(world, "pre-fountain"), () -> {
            calm(world.getServer());
            var find = net.minecraft.entity.boss.dragon.EnderDragonFight.class.getDeclaredMethod("findEndPortal");
            find.setAccessible(true);
            // No EndPortalBlockEntity can point to a closed fountain. Require
            // the vertical fallback across both chunk and negative section edges.
            var buried = new BlockPos(0, -33, 0);
            var closed = new net.minecraft.world.gen.feature.EndPortalFeature(false);
            c.assertTrue(closed.generateIfValid(net.minecraft.world.gen.feature.FeatureConfig.DEFAULT, world,
                    world.getChunkManager().getChunkGenerator(), net.minecraft.util.math.random.Random.create(1), buried),
                    "native closed fountain generation");
            var scan = new net.minecraft.entity.boss.dragon.EnderDragonFight(world, 77L,
                    net.minecraft.entity.boss.dragon.EnderDragonFight.Data.DEFAULT);
            c.assertTrue(find.invoke(scan) != null && scan.toData().exitPortalLocation().orElseThrow().equals(buried),
                    "native vertical fallback finds the exact buried fountain center");
            var origin = new BlockPos(0, 180, 0);
            var feature = new net.minecraft.world.gen.feature.EndPortalFeature(true);
            c.assertTrue(feature.generateIfValid(net.minecraft.world.gen.feature.FeatureConfig.DEFAULT, world,
                    world.getChunkManager().getChunkGenerator(), net.minecraft.util.math.random.Random.create(1), origin), "native fountain generation");
            c.assertTrue(world.getBlockState(origin).isOf(Blocks.OBSIDIAN), "native fountain bedrock becomes mineable crystal-compatible obsidian");
            c.assertTrue(world.getBlockState(origin.add(1, 0, 0)).isOf(Blocks.END_PORTAL), "native portal blocks remain usable");
            var data = new net.minecraft.entity.boss.dragon.EnderDragonFight.Data(false, true, true, false,
                    java.util.Optional.empty(), java.util.Optional.of(origin), java.util.Optional.empty());
            var fight = new net.minecraft.entity.boss.dragon.EnderDragonFight(world, 77L, data);
            c.assertTrue(find.invoke(fight) != null, "actual native fountain pattern discovers the replacement structure");
            for (var direction : net.minecraft.util.math.Direction.Type.HORIZONTAL) {
                var base = origin.up().offset(direction, 2);
                var crystal = new net.minecraft.entity.decoration.EndCrystalEntity(world, base.getX() + 0.5, base.getY(), base.getZ() + 0.5);
                world.spawnEntity(crystal);
            }
            fight.respawnDragon();
            c.assertTrue(world.getBlockState(buried).isOf(Blocks.END_STONE),
                    "native respawn also found and removed the buried closed fountain");
            var state = net.minecraft.entity.boss.dragon.EnderDragonFight.class.getDeclaredField("dragonSpawnState");
            state.setAccessible(true);
            c.assertTrue(state.get(fight) == net.minecraft.entity.boss.dragon.EnderDragonSpawnState.START,
                    "actual native crystal-driven respawn starts and its pattern-removal loop terminates");
            var pos = new BlockPos.Mutable();
            for (int y = 179; y < 184; y++) for (int z = -4; z <= 4; z++) for (int x = -4; x <= 4; x++)
                c.assertTrue(!world.getBlockState(pos.set(x, y, z)).isOf(Blocks.BEDROCK), "runtime fountain remains free of bedrock");
            return true;
        }, AllDimensionsGameTest.retireArena(world), once(() -> {
            var storage = world.getChunkManager().threadedAnvilChunkStorage;
            storage.completeAll();
            // The final negative portal search visits the complete arena. Read through
            // storage, one column at a time, without generating a missing chunk.
            for (int x = -8; x <= 8; x++) for (int z = -8; z <= 8; z++) {
                var pos = new ChunkPos(x, z);
                var saved = storage.getNbt(pos).join().orElseThrow(() -> new AssertionError("missing arena chunk " + pos));
                c.assertTrue(ChunkStatus.byId(saved.getString("Status")) == ChunkStatus.FULL
                        && saved.contains("xPos", 3) && saved.getInt("xPos") == x
                        && saved.contains("zPos", 3) && saved.getInt("zPos") == z, "saved FULL arena column " + pos);
            }
        })));
    }

    /** The three-biome checkerboard has no delta features. Every source must have its own queued update. */
    static List<String> springs(TestContext c, ServerWorld world, int cx, int cz, NbtCompound generated) {
        return springs(c, world, cx, cz, generated, java.util.Map.of());
    }

    private static List<String> springs(TestContext c, ServerWorld world, int cx, int cz, NbtCompound generated,
            java.util.Map<BlockPos, net.minecraft.block.BlockState> deltas) {
        var chunk = world.getChunk(cx, cz);
        var remaining = new java.util.HashSet<BlockPos>();
        var pos = new BlockPos.Mutable();
        for (var entry : deltas.entrySet()) {
            var at = entry.getKey().add(cx * 16, 0, cz * 16);
            c.assertTrue(chunk.getBlockState(at) == entry.getValue(), "private delta differs from FULL at " + at);
            c.assertTrue(world.getLightLevel(LightType.BLOCK, at) >= entry.getValue().getLuminance(), "delta light at " + at);
        }
        for (int y = chunk.getBottomY(); y < chunk.getTopY(); y++)
            for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                pos.set(cx * 16 + x, y, cz * 16 + z);
                if (!chunk.getBlockState(pos).isOf(Blocks.LAVA)) continue;
                c.assertTrue(chunk.getFluidState(pos).isStill() && world.getLightLevel(LightType.BLOCK, pos) == 15,
                        "lava source state and emission at " + pos);
                if (deltas.containsKey(new BlockPos(x, y, z))) {
                    c.assertTrue(!chunk.getFluidTickScheduler().isQueued(pos, net.minecraft.fluid.Fluids.LAVA),
                            "delta lava incorrectly scheduled as a spring at " + pos);
                    continue;
                }
                c.assertTrue(chunk.getFluidTickScheduler().isQueued(pos, net.minecraft.fluid.Fluids.LAVA),
                        "missing native spring tick at " + pos);
                remaining.add(new BlockPos(x, y, z));
            }
        var ticks = new ArrayList<String>();
        for (var tag : generated.getList("fluid_ticks", 10)) {
            var tick = (NbtCompound)tag;
            var local = new BlockPos(tick.getInt("x"), tick.getInt("y"), tick.getInt("z"));
            c.assertTrue("minecraft:lava".equals(tick.getString("i")) && tick.contains("t", 3) && tick.getInt("t") == 0
                    && tick.contains("p", 3) && tick.getInt("p") == 0 && remaining.remove(local),
                    "unexpected or duplicate spring update " + tick);
            ticks.add(local.getX() + " " + local.getY() + " " + local.getZ());
        }
        c.assertTrue(!ticks.isEmpty() && remaining.isEmpty(), "missing saved spring updates " + remaining.size());
        System.out.println("UNBOUND_SPRINGS " + world.getRegistryKey().getValue() + " queued=" + ticks.size());
        return ticks;
    }

    static List<String> hugeFungi(TestContext c, ServerWorld world, int cx, int cz, boolean checkerboard) {
        var result = new ArrayList<String>();
        var pos = new BlockPos.Mutable();
        int rooted = 0, stems = 0, lights = 0, faces = 0;
        for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) {
            var chunk = world.getChunk(cx + dx, cz + dz);
            for (int i = 0; i < chunk.getSectionArray().length; i++) {
                var section = chunk.getSection(i);
                if (!section.hasAny(state -> state.isOf(Blocks.CRIMSON_STEM) || state.isOf(Blocks.WARPED_STEM)
                        || state.isOf(Blocks.SHROOMLIGHT) || state.isOf(Blocks.WARPED_WART_BLOCK)
                        || state.isOf(Blocks.NETHER_WART_BLOCK))) continue;
                for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                    var state = section.getBlockState(x, y, z);
                    boolean stem = state.isOf(Blocks.CRIMSON_STEM) || state.isOf(Blocks.WARPED_STEM);
                    boolean light = state.isOf(Blocks.SHROOMLIGHT);
                    if (!stem && !light && !state.isOf(Blocks.WARPED_WART_BLOCK) && !state.isOf(Blocks.NETHER_WART_BLOCK)) continue;
                    pos.set((cx + dx) * 16 + x, chunk.getBottomY() + 16 * i + y, (cz + dz) * 16 + z);
                    if (stem) {
                        stems++;
                        var base = state.isOf(Blocks.CRIMSON_STEM) ? Blocks.CRIMSON_NYLIUM : Blocks.WARPED_NYLIUM;
                        if (chunk.getBlockState(pos.down()).isOf(base) && chunk.getBlockState(pos.up()) == state) rooted++;
                    }
                    if (light) {
                        lights++;
                        c.assertTrue(world.getLightLevel(LightType.BLOCK, pos) == 15, "shroomlight emission at " + pos);
                        for (var direction : net.minecraft.util.math.Direction.values()) {
                            var next = pos.offset(direction);
                            // Do not pull in a fourth column beyond the prepared FULL neighborhood.
                            if (Math.abs((next.getX() >> 4) - cx) > 1 || Math.abs((next.getZ() >> 4) - cz) > 1
                                    || world.isOutOfHeightLimit(next) || !world.isAir(next)) continue;
                            c.assertTrue(world.getLightLevel(LightType.BLOCK, next) == 14, "air beside shroomlight at " + next);
                            result.add("face " + (dx * 16 + x) + " " + pos.getY() + " " + (dz * 16 + z) + " " + direction);
                            faces++;
                        }
                    }
                    if (checkerboard) c.assertTrue(!state.isOf(Blocks.WARPED_STEM) && !state.isOf(Blocks.WARPED_WART_BLOCK),
                            "warped fungus outside its assigned biomes");
                    result.add((dx * 16 + x) + " " + pos.getY() + " " + (dz * 16 + z) + " " + state);
                }
            }
        }
        System.out.println("UNBOUND_HUGE_FUNGI " + world.getRegistryKey().getValue() + " stems=" + stems
                + " rooted=" + rooted + " lights=" + lights + " exposed=" + faces);
        if (checkerboard) c.assertTrue(rooted > 0 && lights > 0 && faces > 0, "need rooted huge crimson fungus and exposed shroomlight");
        return result;
    }

    static List<String> vines(TestContext c, ServerWorld world, int cx, int cz, boolean checkerboard) {
        var result = new ArrayList<String>();
        var pos = new BlockPos.Mutable();
        int bodies = 0, tips = 0, warts = 0;
        for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) {
            var chunk = world.getChunk(cx + dx, cz + dz);
            for (int i = 0; i < chunk.getSectionArray().length; i++) {
                var section = chunk.getSection(i);
                if (!section.hasAny(state -> state.isOf(Blocks.NETHER_WART_BLOCK)
                        || state.isOf(Blocks.WEEPING_VINES_PLANT) || state.isOf(Blocks.WEEPING_VINES)
                        || state.isOf(Blocks.TWISTING_VINES_PLANT) || state.isOf(Blocks.TWISTING_VINES))) continue;
                for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                    var state = section.getBlockState(x, y, z);
                    boolean up = state.isOf(Blocks.TWISTING_VINES_PLANT) || state.isOf(Blocks.TWISTING_VINES);
                    if (up) c.assertTrue(!checkerboard, "unexpected warped vine on the three-biome board");
                    var head = up ? Blocks.TWISTING_VINES : Blocks.WEEPING_VINES;
                    var plant = up ? Blocks.TWISTING_VINES_PLANT : Blocks.WEEPING_VINES_PLANT;
                    boolean tip = state.isOf(head), body = state.isOf(plant);
                    if (!body && !tip && !state.isOf(Blocks.NETHER_WART_BLOCK)) continue;
                    pos.set((cx + dx) * 16 + x, chunk.getBottomY() + 16 * i + y, (cz + dz) * 16 + z);
                    if ((tip || body) && (up ? pos.getY() > chunk.getBottomY() : pos.getY() + 1 < chunk.getTopY()))
                        c.assertTrue(state.canPlaceAt(world, pos), "detached vine at " + pos);
                    if (body) {
                        bodies++;
                        if (up ? pos.getY() + 1 < chunk.getTopY() : pos.getY() > chunk.getBottomY()) {
                            var next = chunk.getBlockState(up ? pos.up() : pos.down());
                            c.assertTrue(next.isOf(plant) || next.isOf(head),
                                    "missing vine tip at " + pos);
                        }
                    } else if (tip) {
                        int age = state.get(net.minecraft.block.AbstractPlantStemBlock.AGE);
                        c.assertTrue(age >= 17 && age <= 25, "unexpected generated vine age at " + pos);
                        tips++;
                    } else warts++;
                    result.add((dx * 16 + x) + " " + pos.getY() + " " + (dz * 16 + z) + " " + state);
                }
            }
        }
        System.out.println("UNBOUND_VINES " + world.getRegistryKey().getValue() + " tips=" + tips
                + " bodies=" + bodies + " wart=" + warts);
        if (checkerboard) c.assertTrue(tips > 0 && bodies > 0 && warts > 0, "need native wart and complete vines");
        return result;
    }

    /** Basalt is also terrain. Count only shafts replacing at least three consecutive air cells. */
    static List<String> pillars(TestContext c, ServerWorld world, int cx, int cz, boolean checkerboard) {
        var manager = world.getChunkManager();
        var generator = manager.getChunkGenerator();
        var shafts = new ArrayList<String>();
        for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) {
            var chunk = world.getChunk(cx + dx, cz + dz);
            for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                net.minecraft.world.gen.chunk.VerticalBlockSample base = null;
                int bx = (cx + dx) * 16 + x, bz = (cz + dz) * 16 + z;
                int start = chunk.getBottomY();
                for (int y = start; y <= chunk.getTopY(); y++) {
                    if (y < chunk.getTopY() && chunk.getSection((y - chunk.getBottomY()) >> 4)
                            .getBlockState(x, y & 15, z).isOf(Blocks.BASALT)) continue;
                    if (y - start >= 3) {
                        if (base == null) base = generator.getColumnSample(bx, bz, world, manager.getNoiseConfig());
                        int air = 0;
                        for (int i = start; i <= y; i++) {
                            if (i < y && base.getState(i).isAir()) air++;
                            else {
                                if (air >= 3) shafts.add((dx * 16 + x) + " " + (i - air) + " " + (dz * 16 + z) + " " + air);
                                air = 0;
                            }
                        }
                    }
                    start = y + 1;
                }
            }
        }
        System.out.println("UNBOUND_PILLARS " + world.getRegistryKey().getValue() + " shafts=" + shafts.size());
        if (checkerboard) c.assertTrue(!shafts.isEmpty(), "need generated basalt shafts in natural air");
        return shafts;
    }

    /** The center and all eight FULL neighbors include the three checkerboard biomes. */
    static List<String> flora(TestContext c, ServerWorld world, int cx, int cz, boolean checkerboard) {
        var positions = new ArrayList<String>();
        var pos = new BlockPos.Mutable();
        int soil = 0, nylium = 0, roots = 0, fungi = 0, edge = 0;
        for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) {
            var chunk = world.getChunk(cx + dx, cz + dz);
            for (int i = 0; i < chunk.getSectionArray().length; i++) {
                var section = chunk.getSection(i);
                if (!section.hasAny(state -> state.isOf(Blocks.CRIMSON_ROOTS) || state.isOf(Blocks.WARPED_ROOTS)
                        || state.isOf(Blocks.NETHER_SPROUTS) || state.isOf(Blocks.CRIMSON_FUNGUS) || state.isOf(Blocks.WARPED_FUNGUS))) continue;
                for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                    var state = section.getBlockState(x, y, z);
                    boolean warpedGround = state.isOf(Blocks.WARPED_ROOTS) || state.isOf(Blocks.NETHER_SPROUTS);
                    if (warpedGround) c.assertTrue(!checkerboard, "unexpected warped vegetation on the three-biome board");
                    boolean root = state.isOf(Blocks.CRIMSON_ROOTS) || warpedGround;
                    if (!root && !state.isOf(Blocks.CRIMSON_FUNGUS) && !state.isOf(Blocks.WARPED_FUNGUS)) continue;
                    pos.set((cx + dx) * 16 + x, chunk.getBottomY() + 16 * i + y, (cz + dz) * 16 + z);
                    var floor = chunk.getBlockState(pos.down());
                    c.assertTrue(state.canPlaceAt(world, pos), "unsupported plant at " + pos + " on " + floor);
                    if (floor.isOf(Blocks.SOUL_SOIL)) soil++;
                    else if (floor.isOf(Blocks.CRIMSON_NYLIUM) || !checkerboard && floor.isOf(Blocks.WARPED_NYLIUM)) nylium++;
                    else c.assertTrue(false, "unexpected test floor " + floor);
                    if (root) roots++; else fungi++;
                    if (x == 0 || z == 0 || x == 15 || z == 15) edge++;
                    positions.add((dx * 16 + x) + " " + pos.getY() + " " + (dz * 16 + z) + " " + state + " " + floor);
                }
            }
        }
        System.out.println("UNBOUND_FLORA " + world.getRegistryKey().getValue() + " soil=" + soil + " nylium=" + nylium
                + " roots=" + roots + " fungi=" + fungi + " edge=" + edge);
        if (checkerboard) c.assertTrue(soil > 0 && nylium > 0 && roots > 0 && fungi > 0 && edge > 0,
                "need real supported roots, weighted fungi and edge placements across checkerboard");
        return positions;
    }

    static List<String> mushrooms(TestContext c, ServerWorld world, int cx, int cz) {
        var chunk = world.getChunk(cx, cz);
        var positions = new ArrayList<String>();
        var pos = new BlockPos.Mutable();
        int red = 0, brown = 0, bright = 0;
        for (int y = chunk.getBottomY(); y < chunk.getTopY(); y++)
            for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                pos.set(cx * 16 + x, y, cz * 16 + z);
                var state = chunk.getBlockState(pos);
                if (!state.isOf(Blocks.BROWN_MUSHROOM) && !state.isOf(Blocks.RED_MUSHROOM)) continue;
                boolean emits = state.isOf(Blocks.BROWN_MUSHROOM);
                int level = world.getLightLevel(LightType.BLOCK, pos);
                var floor = pos.down();
                var host = chunk.getBlockState(floor);
                c.assertTrue(host.isIn(net.minecraft.registry.tag.BlockTags.MUSHROOM_GROW_BLOCK)
                                || host.isOpaqueFullCube(world, floor), "mushroom floor at " + pos);
                c.assertTrue(state.getLuminance() == (emits ? 1 : 0) && level >= state.getLuminance(),
                        "mushroom light at " + pos);
                if (level >= 13) bright++;
                else c.assertTrue(state.canPlaceAt(world, pos), "mushroom survival at " + pos);
                positions.add(x + " " + y + " " + z + " " + level + (emits ? " brown" : " red"));
                if (emits) brown++; else red++;
            }
        System.out.println("UNBOUND_MUSHROOMS " + world.getRegistryKey().getValue() + " red=" + red
                + " brown=" + brown + " bright=" + bright);
        return positions;
    }

    static List<String> fires(TestContext c, ServerWorld world, int cx, int cz) {
        var chunk = world.getChunk(cx, cz);
        var positions = new ArrayList<String>();
        var pos = new BlockPos.Mutable();
        int ordinary = 0, soul = 0, faces = 0;
        for (int y = chunk.getBottomY(); y < chunk.getTopY(); y++)
            for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                pos.set(cx * 16 + x, y, cz * 16 + z);
                var state = chunk.getBlockState(pos);
                if (!state.isOf(Blocks.FIRE) && !state.isOf(Blocks.SOUL_FIRE)) continue;
                boolean blue = state.isOf(Blocks.SOUL_FIRE);
                int emission = blue ? 10 : 15;
                c.assertTrue(chunk.getBlockState(pos.down()).isOf(blue ? Blocks.SOUL_SOIL : Blocks.NETHERRACK),
                        "wrong fire ground at " + pos + ": " + state + " on " + chunk.getBlockState(pos.down()));
                c.assertTrue(state == state.getBlock().getDefaultState() && state.canPlaceAt(world, pos),
                        "unsupported or altered fire at " + pos + ": " + state + " on " + chunk.getBlockState(pos.down()));
                c.assertTrue(world.getLightLevel(LightType.BLOCK, pos) >= emission, "fire emission at " + pos);
                for (var direction : net.minecraft.util.math.Direction.values()) {
                    var next = pos.offset(direction);
                    if (chunk.isOutOfHeightLimit(next) || !world.getBlockState(next).isAir()) continue;
                    c.assertTrue(world.getLightLevel(LightType.BLOCK, next) >= emission - 1, "air beside fire at " + next);
                    faces++;
                }
                positions.add(x + " " + y + " " + z + (blue ? " soul" : " fire"));
                if (blue) soul++; else ordinary++;
            }
        c.assertTrue(ordinary > 0 && faces > 0, "expected naturally generated fire and exposed faces");
        System.out.println("UNBOUND_FIRE " + world.getRegistryKey().getValue() + " ordinary=" + ordinary
                + " soul=" + soul + " exposed=" + faces);
        return positions;
    }

    /** Call after the 3x3 FULL neighborhood has completed actual native lighting. */
    static List<String> glowstone(TestContext c, ServerWorld world, int cx, int cz) {
        var chunk = world.getChunk(cx, cz);
        var positions = new ArrayList<String>();
        var pos = new BlockPos.Mutable();
        int faces = 0, edges = 0;
        for (int y = chunk.getBottomY(); y < chunk.getTopY(); y++)
            for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                pos.set(cx * 16 + x, y, cz * 16 + z);
                if (!chunk.getBlockState(pos).isOf(Blocks.GLOWSTONE)) continue;
                positions.add(x + " " + y + " " + z);
                c.assertTrue(world.getLightLevel(LightType.BLOCK, pos) == 15, "glowstone emission at " + pos);
                for (var direction : net.minecraft.util.math.Direction.values()) {
                    var next = pos.offset(direction);
                    if (world.isOutOfHeightLimit(next) || !world.isAir(next)) continue;
                    c.assertTrue(world.getLightLevel(LightType.BLOCK, next) == 14, "adjacent air at " + next);
                    faces++;
                    if (next.getX() >> 4 != cx || next.getZ() >> 4 != cz) edges++;
                }
            }
        c.assertTrue(!positions.isEmpty() && faces > 0, "Nether extension needs exposed glowstone");
        System.out.println("UNBOUND_GLOWSTONE " + world.getRegistryKey().getValue() + " sources=" + positions.size()
                + " exposed=" + faces + " acrossEdge=" + edges);
        return positions;
    }

    private static ExtensionInventory checkNetherClimate(TestContext c, ServerWorld world, int cx, int cz) {
        var generator = (dev.kyoki.unbound.worldgen.LogicalChunkGenerator)world.getChunkManager().getChunkGenerator();
        var report = generator.extensionInventory().orElseThrow();
        c.assertTrue(java.util.Set.copyOf(report.biomes()).equals(java.util.Set.of("minecraft:nether_wastes",
                "minecraft:crimson_forest", "minecraft:warped_forest", "minecraft:soul_sand_valley", "minecraft:basalt_deltas"))
                && report.assignments().size() == 91, "five registered Nether biomes and 91 assignment slots");
        for (var slot : report.assignments()) {
            var key = report.nodes().get(slot.node()).key();
            c.assertTrue(slot.recipe() != null && key.equals(slot.seedKey()), "missing Nether placement " + key);
        }
        var chunk = world.getChunk(cx, cz);
        var seen = new java.util.TreeSet<String>();
        for (int y = chunk.getBottomY() >> 2; y < chunk.getTopY() >> 2; y++) {
            for (int dx = 0; dx < 4; dx++) for (int dz = 0; dz < 4; dz++) {
                int x = cx * 4 + dx, z = cz * 4 + dz;
                var stored = chunk.getBiomeForNoiseGen(x, y, z);
                c.assertTrue(stored.equals(world.getGeneratorStoredBiome(x, y, z)), "Nether palette and runtime query disagree");
                seen.add(stored.getKey().orElseThrow().getValue().toString());
            }
        }
        c.assertTrue(report.biomes().containsAll(seen), "Nether palette outside registered source");
        System.out.println("UNBOUND_NETHER_CLIMATE " + world.getRegistryKey().getValue() + " stored=" + seen);
        return report;
    }

    private static void full(TestContext c, String profile, BigInteger ySector, boolean terrain) {
        ServerWorld a = GenerationGameTest.world(c, GenerationGameTest.key("testvertical" + profile + "a"));
        ServerWorld b = GenerationGameTest.world(c, GenerationGameTest.key("testvertical" + profile + "b"));
        CompletableFuture<RebaseEngine.Result>[] move = new CompletableFuture[2];
        List<CompletableFuture<Optional<NbtCompound>>> previous = new ArrayList<>(2);
        NbtCompound[] snapshots = new NbtCompound[2];
        boolean normal = profile.equals("normal"), islands = profile.equals("amplified") || normal;
        ChunkPos[] samples = new ChunkPos[2];
        BlockPos[] surface = new BlockPos[1];
        run(c, List.of(
                once(() -> {
                    calm(a.getServer());
                    move[0] = engine(a).requestUnoccupied(a, new FrameState(SimulationOrigin.zero(state(a).space()), ySector));
                    move[1] = engine(b).requestUnoccupied(b, new FrameState(new SimulationOrigin(state(b).space(), BigInteger.ONE, BigInteger.ONE.negate()), ySector));
                }),
                until(() -> move[0].isDone() && move[1].isDone()),
                once(() -> {
                    c.assertTrue(move[0].join().ok() && move[1].join().ok(), "actual native remote frame selection");
                    if (islands) surface[0] = islandSurface(
                            (dev.kyoki.unbound.worldgen.LogicalChunkGenerator)a.getChunkManager().getChunkGenerator(),
                            state(a), a.getBottomY() + 64, a.getTopY() - 64, SkyIslands.Biome.FOREST);
                    samples[0] = islands ? new ChunkPos(surface[0]) : new ChunkPos(13, 17);
                    samples[1] = new ChunkPos(samples[0].x - FrameConstants.SECTOR_CHUNKS, samples[0].z + FrameConstants.SECTOR_CHUNKS);
                    if (normal) {
                        c.assertTrue(a.getChunkManager().getWorldChunk(samples[0].x, samples[0].z) == null
                                        && b.getChunkManager().getWorldChunk(samples[1].x, samples[1].z) == null,
                                "the two Normal columns are not already resident");
                        previous.add(a.getChunkManager().threadedAnvilChunkStorage.getNbt(samples[0]));
                        previous.add(b.getChunkManager().threadedAnvilChunkStorage.getNbt(samples[1]));
                    }
                }),
                until(() -> !normal || previous.stream().allMatch(CompletableFuture::isDone)),
                once(() -> {
                    if (normal) c.assertTrue(previous.stream().allMatch(future -> future.join().isEmpty()),
                            "both Normal columns are absent from logical storage before fresh generation");
                    int ax = samples[0].x, az = samples[0].z, bx = samples[1].x, bz = samples[1].z;
                    snapshots[0] = GenerationGameTest.generated(a, ax, az);
                    snapshots[1] = GenerationGameTest.generated(b, bx, bz);
                    GenerationGameTest.compare(c, snapshots[0], snapshots[1], profile + " extension FULL frame pair");
                    dev.kyoki.unbound.worldgen.OreSnapshot.capture(profile, snapshots[0]);
                    if (profile.equals("nether")) {
                        var plans = List.of(checkNetherClimate(c, a, ax, az), checkNetherClimate(c, b, bx, bz));
                        var root = a.getServer().getSavePath(net.minecraft.util.WorldSavePath.ROOT);
                        try {
                            AtomicFiles.write(root.resolve("nether-extension-inventory.json"),
                                    new com.google.gson.GsonBuilder().serializeNulls().create().toJson(plans));
                        } catch (IOException ex) {
                            throw new java.io.UncheckedIOException(ex);
                        }
                        c.assertTrue(hugeFungi(c, a, ax, az, false).equals(hugeFungi(c, b, bx, bz, false)),
                                "translated huge fungus stems, caps and shroomlights");
                        c.assertTrue(vines(c, a, ax, az, false).equals(vines(c, b, bx, bz, false)),
                                "translated wart and vine locations and ages");
                        c.assertTrue(pillars(c, a, ax, az, false).equals(pillars(c, b, bx, bz, false)),
                                "translated basalt shafts in natural air");
                        c.assertTrue(flora(c, a, ax, az, false).equals(flora(c, b, bx, bz, false)),
                                "translated plant and floor locations");
                        c.assertTrue(mushrooms(c, a, ax, az).equals(mushrooms(c, b, bx, bz)),
                                "translated mushroom locations, types and light");
                        c.assertTrue(fires(c, a, ax, az).equals(fires(c, b, bx, bz)), "translated fire locations and types");
                        c.assertTrue(glowstone(c, a, ax, az).equals(glowstone(c, b, bx, bz)), "translated glowstone locations");
                        var poolsA = DeltaReplay.replay(a, ax, az);
                        var poolsB = DeltaReplay.replay(b, bx, bz);
                        c.assertTrue(poolsA.equals(poolsB), "translated delta lava and rims");
                        System.out.println("UNBOUND_DELTA_FULL accepted=" + poolsA.size());
                        c.assertTrue(springs(c, a, ax, az, snapshots[0], poolsA).equals(springs(c, b, bx, bz, snapshots[1], poolsB)),
                                "translated spring tick order and positions");
                    }
                    var chunk = a.getChunk(ax, az);
                    int rock = 0, air = 0, ores = 0, grass = 0, trees = 0;
                    var pos = new BlockPos.Mutable();
                    for (int y = chunk.getBottomY(); y < chunk.getTopY(); y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                        var block = chunk.getBlockState(pos.set(ax * 16 + x, y, az * 16 + z));
                        c.assertTrue(!block.isOf(Blocks.BEDROCK), "generated native chunk has no bedrock");
                        if (block.isAir()) air++; else rock++;
                        String id = net.minecraft.registry.Registries.BLOCK.getId(block.getBlock()).getPath();
                        if (id.endsWith("_ore")) ores++;
                        if (block.isOf(Blocks.GRASS_BLOCK)) grass++;
                        if (block.isOf(Blocks.OAK_LOG) || block.isOf(Blocks.BIRCH_LOG) || block.isOf(Blocks.SPRUCE_LOG)) trees++;
                    }
                    c.assertTrue(air > 0, "FULL chunk has usable open space");
                    // Registry ore distribution is not guaranteed to select this one Normal island column.
                    c.assertTrue(terrain ? rock > 0 && (normal || ores > 0) : rock == 0,
                            profile + " actual terrain policy");
                    c.assertTrue(chunk.isLightOn(), "native FULL lighting completed");
                    if (islands) {
                        c.assertTrue(grass > 0 && trees > 0, "upper FULL chunk has native grass and trees");
                        c.assertTrue(chunk.getBiomeForNoiseGen(surface[0].getX() >> 2, surface[0].getY() >> 2, surface[0].getZ() >> 2)
                                        .matchesKey(net.minecraft.world.biome.BiomeKeys.FOREST),
                                "the native FULL island palette contains its Forest biome");
                    }
                    for (int y : islands ? new int[]{318, 62, -194} : new int[]{chunk.getBottomY() + 1, (chunk.getBottomY() + chunk.getTopY()) / 2, chunk.getTopY() - 2})
                        for (int z : new int[]{1, 8, 14}) for (int x : new int[]{1, 8, 14}) {
                            pos.set(ax * 16 + x, y, az * 16 + z);
                            c.assertTrue(a.getLightLevel(net.minecraft.world.LightType.SKY, pos) == (islands ? 15 : 0), "logical atmosphere or dark extension rule at " + pos);
                            c.assertTrue(a.getLightLevel(net.minecraft.world.LightType.BLOCK, pos) == 0, "unlit extension/void has zero block light");
                        }
                    System.out.println("UNBOUND_VERTICAL_FULL:" + profile + " rock=" + rock + " air=" + air + " ores=" + ores);
                })));
    }
}
