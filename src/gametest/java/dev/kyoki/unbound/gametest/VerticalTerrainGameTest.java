package dev.kyoki.unbound.gametest;

import static dev.kyoki.unbound.gametest.RebaseHarness.*;
import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.frame.RebaseEngine;
import dev.kyoki.unbound.gameplay.TravelChunkRequests;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.FrameConstants;
import dev.kyoki.unbound.spatial.SimulationOrigin;
import dev.kyoki.unbound.spatial.SkyIslands;
import java.math.BigInteger;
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
import net.minecraft.world.Difficulty;
import net.minecraft.world.GameMode;
import net.minecraft.world.LightType;
import net.minecraft.world.SpawnHelper;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.WorldChunk;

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
                        assertNativeSpawn(c, world, chunk, net.minecraft.entity.SpawnGroup.MONSTER, surface.getY());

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
        if (skip(c, "d35AmplifiedSkyIslandBehavior", "single", "verify")) return;
        skyIslandBehavior(c, "d35_amplified_sky");
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void d35NormalSkyIslandBehavior(TestContext c) {
        if (skip(c, "d35NormalSkyIslandBehavior", "single", "verify")) return;
        skyIslandBehavior(c, "d35_normal_sky");
    }

    private static void skyIslandBehavior(TestContext c, String dimension) {
        ServerWorld world = GenerationGameTest.world(c, GenerationGameTest.key(dimension));
        var server = world.getServer();
        var manager = server.getPlayerManager();
        var primary = server.getOverworld();
        var selected = new AtomicReference<CompletableFuture<RebaseEngine.Result>>();
        var resident = new AtomicReference<CompletableFuture<Chunk>>();
        var stored = new AtomicReference<CompletableFuture<Optional<NbtCompound>>>();
        BlockPos[] sample = new BlockPos[1];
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
                    var sky = ground.up(6);
                    var roof = sky.up();
                    var lamp = sky.north(3);
                    c.assertTrue(world.getLightLevel(LightType.SKY, sky) == 15
                                    && world.getLightLevel(LightType.BLOCK, lamp.east()) == 0,
                            "before construction, direct sky is 15 and block light is zero");
                    world.setBlockState(roof, Blocks.STONE.getDefaultState());
                    world.setBlockState(lamp, Blocks.GLOWSTONE.getDefaultState());
                    GenerationLightBarrier.awaitNeighborhood(world, at.x, at.z);
                    c.assertTrue(world.getLightLevel(LightType.SKY, sky) < 15, "a built roof casts its own sky shadow");
                    c.assertTrue(world.getLightLevel(LightType.BLOCK, lamp) == 15
                                    && world.getLightLevel(LightType.BLOCK, lamp.east()) == 14,
                            "the native light engine propagates glowstone emission");
                    world.setBlockState(roof, Blocks.AIR.getDefaultState());
                    world.setBlockState(lamp, Blocks.AIR.getDefaultState());
                    GenerationLightBarrier.awaitNeighborhood(world, at.x, at.z);
                    c.assertTrue(world.getLightLevel(LightType.SKY, sky) == 15
                                    && world.getLightLevel(LightType.BLOCK, lamp.east()) == 0,
                            "after both removals, native sky is restored and block emission is gone");

                    previousTime[0] = primary.getTimeOfDay();
                    previousDifficulty[0] = server.getSaveProperties().getDifficulty();
                    server.setDifficulty(Difficulty.NORMAL, true);
                    primary.setTimeOfDay(18000);
                    world.calculateAmbientDarkness();
                    var feet = ground.up();
                    observer[0] = player(server, world, dimension.equals("d35_normal_sky") ? "SkyD35Normal" : "SkyD35Amp",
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
                once(() -> {
                    System.out.println("UNBOUND_D35_SKY_BEHAVIOR:" + dimension
                            + " native terrain shadow, roof removal, block light, zombie targeting and path");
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

    private static List<net.minecraft.entity.EntityType<?>> assertNativeSpawn(TestContext c, ServerWorld world, net.minecraft.world.chunk.WorldChunk chunk,
            net.minecraft.entity.SpawnGroup group, int surfaceY) {
        var admitted = new java.util.ArrayList<net.minecraft.entity.mob.MobEntity>();
        for (int attempt = 0; attempt < 1024 && admitted.isEmpty(); attempt++) {
            net.minecraft.world.SpawnHelper.spawnEntitiesInChunk(group, world, chunk, (type, at, owner) -> true,
                    (mob, owner) -> admitted.add(mob));
        }
        c.assertTrue(!admitted.isEmpty(), "native " + group + " spawning admits a mob around the high island");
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
        run(c, List.of(() -> {
            calm(world.getServer());
            var origin = new BlockPos(0, 180, 0);
            var feature = new net.minecraft.world.gen.feature.EndPortalFeature(true);
            c.assertTrue(feature.generateIfValid(net.minecraft.world.gen.feature.FeatureConfig.DEFAULT, world,
                    world.getChunkManager().getChunkGenerator(), net.minecraft.util.math.random.Random.create(1), origin), "native fountain generation");
            c.assertTrue(world.getBlockState(origin).isOf(Blocks.OBSIDIAN), "native fountain bedrock becomes mineable crystal-compatible obsidian");
            c.assertTrue(world.getBlockState(origin.add(1, 0, 0)).isOf(Blocks.END_PORTAL), "native portal blocks remain usable");
            var data = new net.minecraft.entity.boss.dragon.EnderDragonFight.Data(false, true, true, false,
                    java.util.Optional.empty(), java.util.Optional.of(origin), java.util.Optional.empty());
            var fight = new net.minecraft.entity.boss.dragon.EnderDragonFight(world, 77L, data);
            var find = net.minecraft.entity.boss.dragon.EnderDragonFight.class.getDeclaredMethod("findEndPortal");
            find.setAccessible(true);
            c.assertTrue(find.invoke(fight) != null, "actual native fountain pattern discovers the replacement structure");
            for (var direction : net.minecraft.util.math.Direction.Type.HORIZONTAL) {
                var base = origin.up().offset(direction, 2);
                var crystal = new net.minecraft.entity.decoration.EndCrystalEntity(world, base.getX() + 0.5, base.getY(), base.getZ() + 0.5);
                world.spawnEntity(crystal);
            }
            fight.respawnDragon();
            var state = net.minecraft.entity.boss.dragon.EnderDragonFight.class.getDeclaredField("dragonSpawnState");
            state.setAccessible(true);
            c.assertTrue(state.get(fight) == net.minecraft.entity.boss.dragon.EnderDragonSpawnState.START,
                    "actual native crystal-driven respawn starts and its pattern-removal loop terminates");
            var pos = new BlockPos.Mutable();
            for (int y = 179; y < 184; y++) for (int z = -4; z <= 4; z++) for (int x = -4; x <= 4; x++)
                c.assertTrue(!world.getBlockState(pos.set(x, y, z)).isOf(Blocks.BEDROCK), "runtime fountain remains free of bedrock");
            return true;
        }));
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
