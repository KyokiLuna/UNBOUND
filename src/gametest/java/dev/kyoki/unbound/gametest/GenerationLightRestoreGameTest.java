package dev.kyoki.unbound.gametest;

import static dev.kyoki.unbound.gametest.RebaseHarness.*;

import com.mojang.datafixers.util.Either;
import java.lang.reflect.InvocationTargetException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.world.ServerLightingProvider;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.server.world.ChunkHolder;
import net.minecraft.state.property.Properties;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.ChunkSerializer;
import net.minecraft.world.LightType;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.WrapperProtoChunk;

/** Restoring an already-lit FULL cache must retain emission arriving through an existing neighbor halo. */
public final class GenerationLightRestoreGameTest implements FabricGameTest {
    private static final int CX = 17, CZ = 23, Y = 27;
    private static final net.minecraft.server.world.ChunkTicketType<ChunkPos> RESTORE_RESIDENCY =
            net.minecraft.server.world.ChunkTicketType.create("unbound_light_restore_fixture", java.util.Comparator.comparingLong(ChunkPos::toLong));

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void genRestoredLightRetainsNeighborEmission(TestContext c) {
        if (skip(c, "genRestoredLightRetainsNeighborEmission", "single", "verify")) return;
        var world = GenerationGameTest.world(c, GenerationGameTest.key("testgenlightrestore"));
        var edge = pos(0, Y, 8); var centerSource = pos(4, Y, 10); var westSource = pos(-3, Y, 8);
        NbtCompound[] saved = new NbtCompound[1], immutableInput = new NbtCompound[1];
        @SuppressWarnings("unchecked") CompletableFuture<Chunk>[] restored = new CompletableFuture[1];
        @SuppressWarnings("unchecked") Map<BlockPos, BlockState>[] geometry = new Map[1];
        var pins = new java.util.ArrayList<ChunkPos>();
        var owners = new LinkedHashMap<Long, net.minecraft.world.chunk.WorldChunk>();
        Runnable release = () -> {
            for (var pos : pins) world.getChunkManager().removeTicket(RESTORE_RESIDENCY, pos, 0, pos);
            pins.clear();
        };
        releaseOnCompletion(c, release);
        var steps = new java.util.ArrayList<Step>(List.of(
                once(() -> {
                    calm(world.getServer());
                    // getChunk's UNKNOWN ticket expires after one native tick. This fixture
                    // intentionally retains the installed block-world across its async restore.
                    for (int z = CZ - 1; z <= CZ + 1; z++) for (int x = CX - 2; x <= CX + 1; x++) {
                        var pos = new ChunkPos(x, z); pins.add(pos);
                        world.getChunkManager().addTicket(RESTORE_RESIDENCY, pos, 0, pos);
                    }
                    GenerationGameTest.generated(world, CX, CZ);
                    GenerationGameTest.generated(world, CX - 1, CZ);
                    for (var pos : pins) owners.put(pos.toLong(), world.getChunk(pos.x, pos.z));
                    assertRestoreOwners(c, world, owners);
                    // Remove other emitters only inside the maximum incoming light radius. Carve
                    // the two-source corridor so this native fixture has a known exact 7→4/1 field.
                    for (BlockPos at : influence(edge).keySet())
                        if (world.getBlockState(at).getLuminance() > 0) set(world, at, Blocks.AIR.getDefaultState());
                    for (int y = Y - 3; y <= Y + 3; y++) for (int z = 4; z <= 14; z++) for (int x = -6; x <= 9; x++)
                        set(world, pos(x, y, z), Blocks.AIR.getDefaultState());
                    set(world, centerSource.up(), Blocks.STONE.getDefaultState());
                    set(world, westSource.up(), Blocks.STONE.getDefaultState());
                    set(world, centerSource, lichen());
                    GenerationLightBarrier.awaitNeighborhood(world, CX, CZ);
                    c.assertTrue(light(world, centerSource) == 7 && light(world, edge) == 1,
                            "center-only native fixture must produce source7 and saved edge1");
                    saved[0] = ChunkSerializer.serialize(world, world.getChunk(CX, CZ));
                    immutableInput[0] = saved[0].copy();
                    c.assertTrue(saved[0].getString("Status").equals("minecraft:full") && saved[0].getBoolean("isLightOn"),
                            "the captured cache must be actual already-lit FULL data");

                    // Use vanilla's real provider unload path, including disabled columns and
                    // retained neighbor halos. The block-world remains installed and immutable:
                    // this fixture isolates cache restoration, not holder/entity unload behavior.
                    unloadLighting(world.getChunkManager().getLightingProvider(), new ChunkPos(CX, CZ));
                    GenerationLightBarrier.awaitNeighborhood(world, CX, CZ);
                    set(world, westSource, lichen());
                    GenerationLightBarrier.awaitNeighborhood(world, CX, CZ);
                    c.assertTrue(light(world, westSource) == 7 && light(world, edge) == 4,
                            "real west emission must already reach the retained center halo before restoration");
                    geometry[0] = influence(edge);
                    geometry[0].replaceAll((at, ignored) -> world.getBlockState(at));
                    var decoded = ChunkSerializer.deserialize(world, world.getPointOfInterestStorage(), new ChunkPos(CX, CZ), saved[0].copy());
                    c.assertTrue(decoded instanceof WrapperProtoChunk, "FULL cache must take the native loaded WorldChunk path");
                    var loaded = ((WrapperProtoChunk) decoded).getWrappedChunk();
                    c.assertTrue(loaded.isLightOn(), "the original FULL light flag must survive native decoding");
                    var lighting = world.getChunkManager().getLightingProvider();
                    var templates = world.getServer().getStructureTemplateManager();
                    Function<Chunk, CompletableFuture<Either<Chunk, ChunkHolder.Unloaded>>> converter =
                            chunk -> CompletableFuture.completedFuture(Either.left(chunk));
                    restored[0] = ChunkStatus.INITIALIZE_LIGHT.runLoadTask(world, templates, lighting, converter, decoded)
                            .thenCompose(result -> ChunkStatus.LIGHT.runLoadTask(world, templates, lighting, converter, result.left().orElseThrow()))
                            .thenApply(result -> result.left().orElseThrow());
                }),
                until(() -> {
                    assertRestoreOwners(c, world, owners);
                    world.getChunkManager().getLightingProvider().tick();
                    world.getChunkManager().executeQueuedTasks();
                    return restored[0].isDone();
                }),
                once(() -> {
                    restored[0].join();
                    assertRestoreOwners(c, world, owners);
                    GenerationLightBarrier.awaitNeighborhood(world, CX, CZ);
                    assertRestoreOwners(c, world, owners);
                    for (var entry : geometry[0].entrySet())
                        c.assertTrue(world.getBlockState(entry.getKey()) == entry.getValue(), "light restoration changed block geometry at " + entry.getKey());
                    c.assertTrue(saved[0].equals(immutableInput[0]), "native restoration must not mutate saved input");
                    c.assertTrue(light(world, centerSource) == 7 && light(world, westSource) == 7,
                            "both actual emitters must remain lit after initialization: center=" + light(world, centerSource)
                                    + ", west=" + light(world, westSource) + ", edge=" + light(world, edge));
                    c.assertTrue(light(world, edge) == 4,
                            "already-lit FULL restoration lost incoming west emission: expected4 actual=" + light(world, edge));
                })));
        steps.add(once(release));
        var guarded = new java.util.ArrayList<Step>();
        for (var step : steps) guarded.add(() -> {
            try { return step.run(); }
            catch (Exception | Error failure) { release.run(); throw failure; }
        });
        run(c, guarded);
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void genNativeCompleteBandRetainsUnsavedLowerHalo(TestContext c) {
        if (skip(c, "genNativeCompleteBandRetainsUnsavedLowerHalo", "single", "verify")) return;
        var world = GenerationGameTest.world(c, GenerationGameTest.key("canonical_sections"));
        final int ax = 2510, az = -2530, floorY = -64;
        var targetPos = new ChunkPos(ax, az);
        var emitter = new BlockPos(ax * 16 - 1, floorY - 2, az * 16 + 8);
        var probe = emitter.east();
        var shaft = new BlockPos(ax * 16 - 1, floorY, az * 16 + 10);
        var halo = new BlockPos(ax * 16, floorY - 1, shaft.getZ());
        var inputs = new LinkedHashMap<Long, Chunk>();
        var neighbors = new LinkedHashMap<Long, net.minecraft.world.chunk.WorldChunk>();
        var pins = new LinkedHashMap<ChunkPos, Integer>();
        @SuppressWarnings("unchecked") CompletableFuture<?>[] loading = new CompletableFuture<?>[1];
        @SuppressWarnings("unchecked") CompletableFuture<Chunk>[] full = new CompletableFuture[1];
        net.minecraft.world.chunk.light.LightingProvider[] expected = new net.minecraft.world.chunk.light.LightingProvider[1];
        Runnable release = () -> {
            pins.forEach((pos, radius) -> world.getChunkManager().removeTicket(RESTORE_RESIDENCY, pos, radius, pos));
            pins.clear();
        };
        releaseOnCompletion(c, release);
        var steps = new java.util.ArrayList<Step>(List.of(
                once(() -> {
                    calm(world.getServer());
                    c.assertTrue(world.getBottomY() == -768 && world.getHeight() == 1536 && state(world).isZero(),
                            "complete-band fixture uses the unchanged zero-frame native1536 window");
                    int initRadius = net.minecraft.server.world.ChunkLevels.getLevelFromStatus(ChunkStatus.FULL)
                            - net.minecraft.server.world.ChunkLevels.getLevelFromStatus(ChunkStatus.INITIALIZE_LIGHT);
                    var futures = new java.util.ArrayList<CompletableFuture<?>>();
                    for (int z = az - 1; z <= az + 1; z++) for (int x = ax - 1; x <= ax + 1; x++) {
                        var pos = new ChunkPos(x, z); int radius = pos.equals(targetPos) ? initRadius : 0;
                        pins.put(pos, radius);
                        world.getChunkManager().addTicket(RESTORE_RESIDENCY, pos, radius, pos);
                        futures.add(world.getChunkManager().getChunkFutureSyncOnMainThread(x, z,
                                pos.equals(targetPos) ? ChunkStatus.INITIALIZE_LIGHT : ChunkStatus.FULL, true));
                    }
                    loading[0] = CompletableFuture.allOf(futures.toArray(CompletableFuture[]::new));
                }),
                until(() -> loading[0].isDone()),
                once(() -> {
                    loading[0].join();
                    for (int z = az - 1; z <= az + 1; z++) for (int x = ax - 1; x <= ax + 1; x++) {
                        Chunk chunk = world.getChunkManager().getChunk(x, z, ChunkStatus.INITIALIZE_LIGHT, false);
                        if (chunk instanceof WrapperProtoChunk wrapper) chunk = wrapper.getWrappedChunk();
                        c.assertTrue(chunk != null, "complete-band fixture retains its already admitted owner");
                        inputs.put(ChunkPos.toLong(x, z), chunk);
                        if (!chunk.getPos().equals(targetPos)) {
                            c.assertTrue(chunk instanceof net.minecraft.world.chunk.WorldChunk, "all incoming-light owners are actual FULL chunks");
                            neighbors.put(chunk.getPos().toLong(), (net.minecraft.world.chunk.WorldChunk)chunk);
                        }
                    }
                    assertRestoreOwners(c, world, neighbors);
                    var target = inputs.get(targetPos.toLong());
                    var generator = (dev.kyoki.unbound.worldgen.LogicalChunkGenerator)world.getChunkManager().getChunkGenerator();
                    c.assertTrue(target.getClass() == net.minecraft.world.chunk.ProtoChunk.class
                                    && target.getStatus() == ChunkStatus.INITIALIZE_LIGHT && !target.isLightOn(),
                            "the native target remains fresh INITIALIZE_LIGHT before its first LIGHT");
                    c.assertTrue(dev.kyoki.unbound.worldgen.CanonicalLighting.nativeCompleteBand(generator.context(), target),
                            "actual generated Normal terrain must take the complete native-band route");
                    // An edited FULL neighbor is deliberately absent from immutable generator inputs.
                    // Keep the target's entire source floor sealed, but open the donor's real floor
                    // and a native sky shaft. The first lower SKY halo and BLOCK tunnel both matter.
                    for (int y = floorY - 3; y < floorY; y++) for (int z = 8; z <= 10; z++) for (int x = -4; x <= 4; x++) {
                        var at = new BlockPos(ax * 16 + x, y, az * 16 + z);
                        batchSet(world, x < 0 ? inputs.get(ChunkPos.toLong(ax - 1, az)) : target, at, Blocks.AIR.getDefaultState());
                    }
                    for (int y = floorY; y < 320; y++) set(world, new BlockPos(shaft.getX(), y, shaft.getZ()), Blocks.AIR.getDefaultState());
                    set(world, emitter, Blocks.GLOWSTONE.getDefaultState());
                    GenerationLightBarrier.awaitNeighborhood(world, ax, az);
                    assertRestoreOwners(c, world, neighbors);
                    c.assertTrue(world.getChunkManager().getChunk(ax, az) == target,
                            "unsaved donor checks must not replace the unfinished target owner");
                    c.assertTrue(inputs.get(ChunkPos.toLong(ax - 1, az)).needsSaving(), "the edited emitter/shaft donor remains dirty and unsaved");
                    c.assertTrue(dev.kyoki.unbound.worldgen.CanonicalLighting.nativeCompleteBand(generator.context(), target),
                            "underground edits leave all256 target floor states exactly DEEPSLATE");
                    var provider = world.getChunkManager().getLightingProvider();
                    c.assertTrue(provider.get(LightType.BLOCK).getLightLevel(emitter) == 15,
                            "real unsaved underground donor emission is established before target LIGHT");
                    c.assertTrue(provider.get(LightType.SKY).getLightLevel(shaft.down()) == 15,
                            "the real edited shaft supplies SKY15 inside the first lower source halo");
                    expected[0] = batchOracle(world, inputs, dev.kyoki.unbound.pager.mc.CanonicalSkyDomain.Domain.overworld(floorY));
                    c.assertTrue(expected[0].get(LightType.BLOCK).getLightLevel(probe) == 14,
                            "independent native geometry includes underground emission crossing the target edge");
                    c.assertTrue(expected[0].get(LightType.SKY).getLightLevel(halo) > 0,
                            "independent native geometry includes nonzero first-halo SKY beneath the sealed target floor");
                    // Promote through the ordinary holder/status pipeline, including the actual
                    // native LIGHT future, SPAWN and FULL conversion, without importing test arrays.
                    int oldRadius = pins.put(targetPos, 0);
                    world.getChunkManager().addTicket(RESTORE_RESIDENCY, targetPos, 0, targetPos);
                    world.getChunkManager().removeTicket(RESTORE_RESIDENCY, targetPos, oldRadius, targetPos);
                    full[0] = world.getChunkManager().getChunkFutureSyncOnMainThread(ax, az, ChunkStatus.FULL, true)
                            .thenApply(result -> result.left().orElseThrow());
                }),
                until(() -> {
                    assertRestoreOwners(c, world, neighbors);
                    world.getChunkManager().getLightingProvider().tick(); world.getChunkManager().executeQueuedTasks();
                    return full[0].isDone();
                }),
                once(() -> {
                    Chunk chunk = full[0].join();
                    if (chunk instanceof WrapperProtoChunk wrapper) chunk = wrapper.getWrappedChunk();
                    c.assertTrue(chunk == world.getChunkManager().getWorldChunk(ax, az)
                                    && chunk.getStatus() == ChunkStatus.FULL && chunk.isLightOn(),
                            "the native complete-band route returns its actual ready FULL owner");
                    assertRestoreOwners(c, world, neighbors);
                    GenerationLightBarrier.awaitNeighborhood(world, ax, az);
                    assertRestoreOwners(c, world, neighbors);
                    var provider = world.getChunkManager().getLightingProvider();
                    var nbt = ChunkSerializer.serialize(world, chunk);
                    c.assertTrue(nbt.getString("Status").equals("minecraft:full") && chunk.isLightOn(),
                            "the actual FULL owner retains native LIGHT completion");
                    c.assertTrue(!nbt.getBoolean("isLightOn")
                                    && !nbt.contains(dev.kyoki.unbound.pager.mc.CanonicalSkyLight.TAG)
                                    && dev.kyoki.unbound.pager.mc.CanonicalSkyLight.attached(chunk) == null,
                            "unsaved neighboring edits must decline a durable saved-LIGHT certificate");
                    var sections = new java.util.HashMap<Integer, NbtCompound>();
                    for (var element : nbt.getList("sections", net.minecraft.nbt.NbtElement.COMPOUND_TYPE)) {
                        var section = (NbtCompound)element;
                        c.assertTrue(sections.put((int)section.getByte("Y"), section) == null, "FULL serializer has one owner per light section");
                    }
                    var at = new BlockPos.Mutable();
                    for (int sectionY = chunk.getBottomSectionCoord(); sectionY < chunk.getTopSectionCoord(); sectionY++) {
                        var saved = sections.get(sectionY);
                        c.assertTrue(saved != null, "FULL serializer contains each effective light section");
                        for (LightType type : LightType.values()) {
                            byte[] data = saved.getByteArray(type == LightType.SKY ? "SkyLight" : "BlockLight");
                            c.assertTrue(data.length == 2048, "FULL serializer contains complete effective " + type);
                            for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                                at.set(targetPos.getStartX() + x, sectionY * 16 + y, targetPos.getStartZ() + z);
                                int oracle = expected[0].get(type).getLightLevel(at);
                                int actual = provider.get(type).getLightLevel(at);
                                int index = y * 256 + z * 16 + x;
                                int serialized = data[index / 2] >> ((index & 1) * 4) & 15;
                                if (actual != oracle || serialized != oracle)
                                    c.assertTrue(false, "complete native band differs from independent geometry at " + at + " " + type
                                            + ": expected=" + oracle + ", actual=" + actual + ", serialized=" + serialized);
                            }
                        }
                    }
                    c.assertTrue(provider.get(LightType.BLOCK).getLightLevel(probe) == 14
                                    && provider.get(LightType.SKY).getLightLevel(halo) > 0,
                            "FULL retains both unsaved neighbor emission and first lower-halo sky");
                })));
        steps.add(once(release));
        var guarded = new java.util.ArrayList<Step>();
        for (var step : steps) guarded.add(() -> {
            try { return step.run(); }
            catch (Exception | Error failure) { release.run(); throw failure; }
        });
        run(c, guarded);
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void genAmplifiedCompleteBandUsesNativeInitialization(TestContext c) {
        if (skip(c, "genAmplifiedCompleteBandUsesNativeInitialization", "single", "verify")) return;
        var world = GenerationGameTest.world(c, GenerationGameTest.key("testgencompleteamplified"));
        var generator = (dev.kyoki.unbound.worldgen.LogicalChunkGenerator)world.getChunkManager().getChunkGenerator();
        var inputs = new LinkedHashMap<Long, Chunk>();
        var owners = new LinkedHashMap<Long, net.minecraft.world.chunk.WorldChunk>();
        var pins = new LinkedHashMap<ChunkPos, Integer>();
        ChunkPos[] center = new ChunkPos[1];
        int[] islandSurface = new int[1];
        @SuppressWarnings("unchecked") CompletableFuture<?>[] loading = new CompletableFuture<?>[2];
        net.minecraft.world.chunk.light.LightingProvider[] oracle = new net.minecraft.world.chunk.light.LightingProvider[1];
        Runnable release = () -> {
            pins.forEach((pos, radius) -> world.getChunkManager().removeTicket(RESTORE_RESIDENCY, pos, radius, pos));
            pins.clear();
        };
        releaseOnCompletion(c, release);
        var steps = new java.util.ArrayList<Step>(List.of(
                once(() -> {
                    calm(world.getServer());
                    c.assertTrue(world.getBottomY() == -768 && world.getHeight() == 1536 && state(world).isZero(),
                            "dedicated Amplified source fixture starts in its original native1536 frame");
                    var context = generator.context();
                    // Select a known island body using the actual extension column sampler.
                    var islands = dev.kyoki.unbound.spatial.SkyIslands.map(context.worldSeed(),
                            new dev.kyoki.unbound.spatial.SimulationOrigin(new dev.kyoki.unbound.spatial.SpaceId(generator.logicalDimension().toString()),
                                    context.frame().origin().sectorX(), context.frame().origin().sectorZ()),
                            context.frame().verticalOrigin(), 0, 0, 0);
                    for (int z = -1096; z < -968 && center[0] == null; z += 2) for (int x = 968; x < 1096; x += 2) {
                        var candidate = new ChunkPos(x, z);
                        var column = islands.column(candidate.getStartX() + 8, 704, candidate.getStartZ() + 8);
                        if (column.surface() - column.bottom() > 16 && column.surface() < 728
                                && column.biome() == dev.kyoki.unbound.spatial.SkyIslands.Biome.FOREST) {
                            center[0] = candidate;
                            islandSurface[0] = column.surface();
                            break;
                        }
                    }
                    c.assertTrue(center[0] != null, "Amplified fixture finds an actual nonempty high extension BODY");
                    int initRadius = net.minecraft.server.world.ChunkLevels.getLevelFromStatus(ChunkStatus.FULL)
                            - net.minecraft.server.world.ChunkLevels.getLevelFromStatus(ChunkStatus.INITIALIZE_LIGHT);
                    var futures = new java.util.ArrayList<CompletableFuture<?>>();
                    for (int z = center[0].z - 1; z <= center[0].z + 1; z++) for (int x = center[0].x - 1; x <= center[0].x + 1; x++) {
                        var pos = new ChunkPos(x, z); pins.put(pos, initRadius);
                        world.getChunkManager().addTicket(RESTORE_RESIDENCY, pos, initRadius, pos);
                        futures.add(world.getChunkManager().getChunkFutureSyncOnMainThread(x, z, ChunkStatus.INITIALIZE_LIGHT, true));
                    }
                    loading[0] = CompletableFuture.allOf(futures.toArray(CompletableFuture[]::new));
                }),
                until(() -> loading[0].isDone()),
                once(() -> {
                    loading[0].join();
                    for (var pos : pins.keySet()) {
                        Chunk chunk = world.getChunkManager().getChunk(pos.x, pos.z, ChunkStatus.INITIALIZE_LIGHT, false);
                        c.assertTrue(chunk != null && chunk.getClass() == net.minecraft.world.chunk.ProtoChunk.class
                                        && chunk.getStatus() == ChunkStatus.INITIALIZE_LIGHT && !chunk.isLightOn(),
                                "Amplified holders retain exact fresh INITIALIZE_LIGHT recipients: " + pos);
                        c.assertTrue(dev.kyoki.unbound.worldgen.CanonicalLighting.nativeCompleteBand(generator.context(), chunk),
                                "actual full-source Amplified recipient must take native LIGHT: " + pos);
                        inputs.put(pos.toLong(), chunk);
                    }
                    var target = inputs.get(center[0].toLong());
                    c.assertTrue(target.getBlockState(center[0].getBlockPos(8, islandSurface[0], 8)).isOf(Blocks.GRASS_BLOCK),
                            "actual island surface raises native light column metadata above the original band");
                    // The independent oracle owns only the actual native source geometry. It has
                    // no extension BODY, no canonical SKY domain, no captured proof and no imports.
                    var biomes = world.getRegistryManager().get(net.minecraft.registry.RegistryKeys.BIOME);
                    var finite = new LinkedHashMap<Long, net.minecraft.world.chunk.ProtoChunk>();
                    for (var input : inputs.values()) {
                        var copy = new net.minecraft.world.chunk.ProtoChunk(input.getPos(), net.minecraft.world.chunk.UpgradeData.NO_UPGRADE_DATA,
                                net.minecraft.world.HeightLimitView.create(-64, 384), biomes, null);
                        for (int section = 0; section < copy.countVerticalSections(); section++) {
                            int y = copy.sectionIndexToCoord(section) * 16;
                            var original = input.getSection(input.getSectionIndex(y)).getBlockStateContainer();
                            var blocks = ((dev.kyoki.unbound.worldgen.GenerationPaletteAccess<BlockState>)original).unbound$independentCopy();
                            copy.getSectionArray()[section] = new net.minecraft.world.chunk.ChunkSection(blocks, copy.getSection(section).getBiomeContainer());
                        }
                        finite.put(copy.getPos().toLong(), copy);
                    }
                    oracle[0] = dev.kyoki.unbound.worldgen.CanonicalLighting.solveProvider(center[0], finite);
                    c.assertTrue(oracle[0].get(LightType.SKY).getLightLevel(center[0].getBlockPos(8, 320, 8)) == 15,
                            "independent finite native source demands SKY15 in the upper AIR halo");
                    var futures = new java.util.ArrayList<CompletableFuture<?>>();
                    for (var entry : pins.entrySet()) {
                        var pos = entry.getKey(); int oldRadius = entry.getValue();
                        world.getChunkManager().addTicket(RESTORE_RESIDENCY, pos, 0, pos);
                        world.getChunkManager().removeTicket(RESTORE_RESIDENCY, pos, oldRadius, pos);
                        entry.setValue(0);
                        futures.add(world.getChunkManager().getChunkFutureSyncOnMainThread(pos.x, pos.z, ChunkStatus.FULL, true));
                    }
                    loading[1] = CompletableFuture.allOf(futures.toArray(CompletableFuture[]::new));
                }),
                until(() -> {
                    world.getChunkManager().getLightingProvider().tick(); world.getChunkManager().executeQueuedTasks();
                    return loading[1].isDone();
                }),
                once(() -> {
                    loading[1].join();
                    for (var pos : pins.keySet()) {
                        var chunk = world.getChunkManager().getWorldChunk(pos.x, pos.z);
                        c.assertTrue(chunk != null && chunk.isLightOn() && chunk.getStatus() == ChunkStatus.FULL,
                                "actual Amplified server INITIALIZE/LIGHT/SPAWN/FULL lifecycle completes: " + pos);
                        owners.put(pos.toLong(), chunk);
                    }
                    assertRestoreOwners(c, world, owners);
                    GenerationLightBarrier.awaitNeighborhood(world, center[0].x, center[0].z);
                    assertRestoreOwners(c, world, owners);
                    var target = owners.get(center[0].toLong());
                    var proof = dev.kyoki.unbound.pager.mc.CanonicalSkyLight.attached(target);
                    c.assertTrue(proof != null && proof.matches(state(world), center[0], target.getBottomSectionCoord(), target.getTopSectionCoord()),
                            "fresh complete Amplified native LIGHT binds reusable exact source authority");
                    for (int floor : proof.floors()) c.assertTrue(floor == Integer.MIN_VALUE,
                            "extension BODY above the native source must not become a false excluded roof");
                    var saved = ChunkSerializer.serialize(world, target);
                    c.assertTrue(saved.getBoolean("isLightOn") && saved.contains(dev.kyoki.unbound.pager.mc.CanonicalSkyLight.TAG),
                            "unchanged real Amplified FULL preserves its fresh LIGHT proof when serialized");
                    var sections = new java.util.HashMap<Integer, NbtCompound>();
                    for (var element : saved.getList("sections", net.minecraft.nbt.NbtElement.COMPOUND_TYPE)) {
                        var section = (NbtCompound)element;
                        c.assertTrue(sections.put((int)section.getByte("Y"), section) == null, "Amplified effective serializer has one light owner per section");
                    }
                    var provider = world.getChunkManager().getLightingProvider(); var at = new BlockPos.Mutable();
                    for (int sectionY = -5; sectionY < 20; sectionY++) for (LightType type : LightType.values()) {
                        var section = sections.get(sectionY);
                        c.assertTrue(section != null, "Amplified FULL contains every original source and lower halo section");
                        byte[] packed = section.getByteArray(type == LightType.SKY ? "SkyLight" : "BlockLight");
                        c.assertTrue(packed.length == 2048, "Amplified FULL stores complete effective " + type);
                        for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                            at.set(center[0].getStartX() + x, sectionY * 16 + y, center[0].getStartZ() + z);
                            int expected = oracle[0].get(type).getLightLevel(at), actual = provider.get(type).getLightLevel(at);
                            int index = y * 256 + z * 16 + x, serialized = packed[index / 2] >> ((index & 1) * 4) & 15;
                            if (actual != expected || serialized != expected)
                                c.assertTrue(false, "actual Amplified source/halo differs at " + at + " " + type
                                        + ": expected=" + expected + ", actual=" + actual + ", serialized=" + serialized);
                        }
                    }
                    for (int y : new int[]{-768, -81, 574}) {
                        int light = y < -80 ? 0 : 15;
                        var outside = center[0].getBlockPos(8, y, 8);
                        c.assertTrue(provider.get(LightType.SKY).getLightLevel(outside) == light,
                                "fresh Amplified SKY follows logical atmosphere and lower extension at " + outside);
                        byte[] packed = sections.get(Math.floorDiv(y, 16)).getByteArray("SkyLight");
                        c.assertTrue(packed.length == 2048, "Amplified FULL persists effective excluded SKY");
                        int index = Math.floorMod(y, 16) * 256 + 8 * 16 + 8;
                        c.assertTrue((packed[index / 2] >> ((index & 1) * 4) & 15) == light, "serialized Amplified SKY matches the active native field");
                    }
                })));
        steps.add(once(release));
        var guarded = new java.util.ArrayList<Step>();
        for (var step : steps) guarded.add(() -> {
            try { return step.run(); }
            catch (Exception | Error failure) { release.run(); throw failure; }
        });
        run(c, guarded);
    }

    private static void assertRestoreOwners(TestContext c, ServerWorld world, Map<Long, net.minecraft.world.chunk.WorldChunk> owners) {
        for (var owner : owners.values()) {
            var position = owner.getPos();
            c.assertTrue(world.getChunkManager().getWorldChunk(position.x, position.z) == owner,
                    "restore fixture lost its installed FULL owner at " + position);
            c.assertTrue(owner.getLevelType() == net.minecraft.server.world.ChunkLevelType.FULL,
                    "restore fixture retains FULL33 without block ticking at " + position + ": " + owner.getLevelType());
        }
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void genFreshLightBatchRetainsMixedNativeNeighbors(TestContext c) {
        if (skip(c, "genFreshLightBatchRetainsMixedNativeNeighbors", "single", "verify")) return;
        var world = GenerationGameTest.world(c, GenerationGameTest.key("testgenlightrestoresky"));
        for (var type : LightType.values()) {
            var provider = world.getChunkManager().getLightingProvider().get(type);
            c.assertTrue(provider instanceof net.minecraft.world.chunk.light.ChunkLightProvider<?, ?> engine
                    && engine.lightStorage.storage instanceof dev.kyoki.unbound.worldgen.GenerationLightColumns.Access access
                    && access.unbound$columns() != null, "logical server initialized the " + type + " column directory");
        }
        final int ax = -47, az = 31;
        var aPos = new ChunkPos(ax, az); var bPos = new ChunkPos(ax + 1, az);
        @SuppressWarnings("unchecked") CompletableFuture<Chunk>[] lit = new CompletableFuture[2];
        @SuppressWarnings("unchecked") CompletableFuture<?>[] loading = new CompletableFuture<?>[1];
        @SuppressWarnings("unchecked") CompletableFuture<dev.kyoki.unbound.frame.RebaseEngine.Result>[] move = new CompletableFuture[1];
        var inputs = new LinkedHashMap<Long, Chunk>();
        net.minecraft.world.chunk.ProtoChunk[] recipients = new net.minecraft.world.chunk.ProtoChunk[2];
        net.minecraft.world.chunk.light.LightingProvider[] before = new net.minecraft.world.chunk.light.LightingProvider[1];
        net.minecraft.world.chunk.light.LightingProvider[] expected = new net.minecraft.world.chunk.light.LightingProvider[1];
        var admitted = new CompletableFuture<Void>(); var setups = new java.util.concurrent.atomic.AtomicInteger();
        var oldEmitter = new BlockPos(ax * 16 - 1, 52, az * 16 + 8);
        var newEmitter = new BlockPos(ax * 16 - 16, 52, az * 16 + 8);
        var oldHole = new BlockPos(ax * 16 - 1, 80, az * 16 + 8);
        var newHole = new BlockPos(ax * 16 - 1, 80, az * 16 + 10);
        var probe = oldEmitter.east();
        var pins = new LinkedHashMap<ChunkPos, Integer>();
        Runnable release = () -> {
            pins.forEach((pos, radius) -> world.getChunkManager().removeTicket(RESTORE_RESIDENCY, pos, radius, pos));
            pins.clear();
        };
        releaseOnCompletion(c, release);
        var steps = new java.util.ArrayList<Step>(List.of(
                once(() -> {
                    calm(world.getServer());
                    move[0] = engine(world).requestUnoccupied(world,
                            new dev.kyoki.unbound.frame.FrameState(state(world).origin(), java.math.BigInteger.valueOf(488)));
                }),
                until(() -> move[0].isDone()),
                once(() -> {
                    c.assertTrue(move[0].join().ok(), "select empty fresh-light fixture");
                    // Preserve each requested native status across asynchronous PRE/POST work.
                    // addTicket computes FULL level minus radius; the derived negative radius
                    // retains INITIALIZE_LIGHT without promoting these fresh Proto holders to FULL.
                    int initRadius = net.minecraft.server.world.ChunkLevels.getLevelFromStatus(ChunkStatus.FULL)
                            - net.minecraft.server.world.ChunkLevels.getLevelFromStatus(ChunkStatus.INITIALIZE_LIGHT);
                    for (int z = az - 1; z <= az + 1; z++) for (int x = ax - 1; x <= ax + 2; x++) {
                        var pos = new ChunkPos(x, z);
                        int radius = x == ax - 1 && z == az ? 0 : initRadius;
                        pins.put(pos, radius);
                        world.getChunkManager().addTicket(RESTORE_RESIDENCY, pos, radius, pos);
                    }
                    var futures = new java.util.ArrayList<CompletableFuture<?>>();
                    futures.add(world.getChunkManager().getChunkFutureSyncOnMainThread(ax - 1, az, ChunkStatus.FULL, true));
                    for (int z = az - 1; z <= az + 1; z++) for (int x = ax - 1; x <= ax + 2; x++)
                        futures.add(world.getChunkManager().getChunkFutureSyncOnMainThread(x, z, ChunkStatus.INITIALIZE_LIGHT, true));
                    loading[0] = CompletableFuture.allOf(futures.toArray(CompletableFuture[]::new));
                }),
                until(() -> loading[0].isDone()),
                once(() -> {
                    loading[0].join();
                    for (int z = az - 1; z <= az + 1; z++) for (int x = ax - 1; x <= ax + 2; x++) {
                        Chunk chunk = world.getChunkManager().getChunk(x, z, ChunkStatus.INITIALIZE_LIGHT, false);
                        if (chunk instanceof WrapperProtoChunk wrapper) chunk = wrapper.getWrappedChunk();
                        inputs.put(ChunkPos.toLong(x, z), chunk);
                        for (var section : chunk.getSectionArray()) c.assertTrue(section.isEmpty(), "fresh fixture must be pristine logical upper void");
                        for (int dz = 0; dz < 16; dz++) for (int dx = 0; dx < 16; dx++) {
                            batchSet(world, chunk, new BlockPos(x * 16 + dx, 0, z * 16 + dz), Blocks.STONE.getDefaultState());
                            batchSet(world, chunk, new BlockPos(x * 16 + dx, 80, z * 16 + dz), Blocks.STONE.getDefaultState());
                        }
                    }
                    assertMixedOwners(c, world, inputs, new ChunkPos(ax - 1, az));
                    for (int i = 0; i < 2; i++) {
                        var chunk = inputs.get((i == 0 ? aPos : bPos).toLong());
                        c.assertTrue(chunk instanceof net.minecraft.world.chunk.ProtoChunk && !(chunk instanceof WrapperProtoChunk)
                                && chunk.getStatus() == ChunkStatus.INITIALIZE_LIGHT, "native holders must retain actual unfinished Proto recipients");
                        recipients[i] = (net.minecraft.world.chunk.ProtoChunk)chunk;
                    }
                    var donor = inputs.get(new ChunkPos(ax - 1, az).toLong());
                    batchSet(world, donor, oldEmitter, Blocks.GLOWSTONE.getDefaultState());
                    batchSet(world, donor, oldHole, Blocks.AIR.getDefaultState());
                    // These real Proto recipients were edited after INITIALIZE_LIGHT solely
                    // to build this fixture; establish their new native surface cutoff explicitly.
                    for (var chunk : inputs.values()) if (chunk instanceof net.minecraft.world.chunk.ProtoChunk) chunk.refreshSurfaceY();
                    before[0] = batchOracle(world, inputs);
                    c.assertTrue(before[0].get(LightType.BLOCK).getLightLevel(probe) == 14, "obsolete imported field really reaches the fresh recipient");
                    var provider = world.getChunkManager().getLightingProvider();
                    for (var chunk : inputs.values()) {
                        for (int index = 0; index < chunk.countVerticalSections(); index++) if (!chunk.getSection(index).isEmpty())
                            provider.setSectionStatus(net.minecraft.util.math.ChunkSectionPos.from(chunk.getPos(), chunk.sectionIndexToCoord(index)), false);
                        provider.propagateLight(chunk.getPos());
                    }
                    GenerationLightBarrier.awaitNeighborhood(world, ax, az);
                    assertMixedOwners(c, world, inputs, new ChunkPos(ax - 1, az));
                    // These are actual mutable FULL-neighbor edits and their normal native checks.
                    batchSet(world, donor, oldEmitter, Blocks.AIR.getDefaultState());
                    batchSet(world, donor, newEmitter, Blocks.GLOWSTONE.getDefaultState());
                    batchSet(world, donor, oldHole, Blocks.STONE.getDefaultState());
                    batchSet(world, donor, newHole, Blocks.AIR.getDefaultState());
                    expected[0] = batchOracle(world, inputs);
                    GenerationLightBarrier.awaitNeighborhood(world, ax, az);
                    assertMixedOwners(c, world, inputs, new ChunkPos(ax - 1, az));
                    var direct = new BlockPos(newHole.getX(), 1, newHole.getZ());
                    var incoming = new BlockPos(ax * 16 - 1, 1, az * 16);
                    c.assertTrue(provider.get(LightType.SKY).getLightLevel(direct) == 15,
                            "fixture new-hole donor must already be a real direct native source before any import: actual="
                                    + provider.get(LightType.SKY).getLightLevel(direct) + ", cutoff=" + donor.getChunkSkyLight().get(direct.getX() & 15, direct.getZ() & 15));
                    c.assertTrue(provider.get(LightType.SKY).getLightLevel(oldHole) == 0,
                            "fixture closed old-hole stone must be dark before any import: actual=" + provider.get(LightType.SKY).getLightLevel(oldHole));
                    c.assertTrue(provider.get(LightType.SKY).getLightLevel(incoming) == expected[0].get(LightType.SKY).getLightLevel(incoming),
                            "fixture incoming donor field must match independent native solve before any import: expected="
                                    + expected[0].get(LightType.SKY).getLightLevel(incoming) + ", actual=" + provider.get(LightType.SKY).getLightLevel(incoming));
                    for (var chunk : recipients) for (int y = provider.getBottomY(); y < provider.getTopY(); y++) for (LightType type : LightType.values())
                        provider.enqueueSectionData(type, net.minecraft.util.math.ChunkSectionPos.from(chunk.getPos(), y),
                                new net.minecraft.world.chunk.ChunkNibbleArray(new byte[2048]));
                    GenerationLightBarrier.awaitNeighborhood(world, ax, az);
                    assertMixedOwners(c, world, inputs, new ChunkPos(ax - 1, az));
                    Runnable setupA = () -> {
                        if (setups.incrementAndGet() != 1) throw new AssertionError("A source setup lost native PRE order");
                    };
                    Runnable setupB = () -> {
                        if (setups.incrementAndGet() != 2) throw new AssertionError("B source setup lost native PRE order");
                    };
                    Runnable a = dev.kyoki.unbound.worldgen.GenerationLightRestore.projectedTask(provider, recipients[0], setupA);
                    Runnable b = dev.kyoki.unbound.worldgen.GenerationLightRestore.projectedTask(provider, recipients[1], setupB);
                    GenerationLightBarrier.beforeUpdates(world, ax, az, () -> {
                        try {
                            queueDirect(provider, before[0], recipients[0]); a.run();
                            if (provider.get(LightType.BLOCK).getLightLevel(probe) != 0)
                                throw new AssertionError("fresh repair must wait for the actual native PRE/update barrier");
                            // Same operation as an ordinary checkBlock PRE, between A and B imports.
                            provider.get(LightType.BLOCK).checkBlock(oldEmitter);
                            provider.get(LightType.BLOCK).checkBlock(newEmitter);
                            provider.get(LightType.SKY).checkBlock(oldHole);
                            provider.get(LightType.SKY).checkBlock(newHole);
                            queueDirect(provider, before[0], recipients[1]); b.run();
                            lit[0] = provider.light(recipients[0], true); lit[1] = provider.light(recipients[1], true);
                            admitted.complete(null);
                        } catch (Throwable failure) { admitted.completeExceptionally(failure); }
                    });
                }),
                until(() -> {
                    assertMixedOwners(c, world, inputs, new ChunkPos(ax - 1, az));
                    world.getChunkManager().getLightingProvider().tick(); world.getChunkManager().executeQueuedTasks();
                    return admitted.isDone() && (admitted.isCompletedExceptionally() || lit[0].isDone() && lit[1].isDone());
                }),
                once(() -> {
                    admitted.join();
                    assertMixedOwners(c, world, inputs, new ChunkPos(ax - 1, az));
                    c.assertTrue(lit[0].join() == recipients[0] && lit[1].join() == recipients[1]
                            && recipients[0].isLightOn() && recipients[1].isLightOn(), "original native LIGHT futures/POST retain the exact recipients");
                    GenerationLightBarrier.awaitNeighborhood(world, ax, az);
                    assertMixedOwners(c, world, inputs, new ChunkPos(ax - 1, az));
                    var provider = world.getChunkManager().getLightingProvider(); var at = new BlockPos.Mutable();
                    for (var target : recipients) for (LightType type : LightType.values())
                        for (int y = target.getBottomY(); y < target.getTopY(); y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                            at.set(target.getPos().getStartX() + x, y, target.getPos().getStartZ() + z);
                            c.assertTrue(provider.get(type).getLightLevel(at) == expected[0].get(type).getLightLevel(at),
                                    "mixed fresh batch differs from actual native final geometry at " + at + " " + type
                                            + ": expected=" + expected[0].get(type).getLightLevel(at) + ", actual=" + provider.get(type).getLightLevel(at)
                                            + ", cutoff=" + target.getChunkSkyLight().get(x, z)
                                            + ", domain=" + dev.kyoki.unbound.pager.mc.CanonicalSkyDomain.of(provider.get(type)));
                        }
                    // A real loaded Wrapper import must retain its immediate repair path.
                    var full = inputs.get(new ChunkPos(ax - 1, az).toLong());
                    var wrapper = new WrapperProtoChunk((net.minecraft.world.chunk.WorldChunk)full, false);
                    var done = new CompletableFuture<Void>();
                    GenerationLightBarrier.beforeUpdates(world, ax - 1, az, () -> {
                        try {
                            var raw = (net.minecraft.world.chunk.light.ChunkLightProvider<?, ?>)provider.get(LightType.BLOCK);
                            raw.enqueueSectionData(net.minecraft.util.math.ChunkSectionPos.from(newEmitter).asLong(),
                                    new net.minecraft.world.chunk.ChunkNibbleArray(new byte[2048]));
                            dev.kyoki.unbound.worldgen.GenerationLightRestore.projectedTask(provider, wrapper, () -> { }).run();
                            if (raw.getLightLevel(newEmitter) != 0)
                                throw new AssertionError("a real FULL Wrapper must install its queued import in the immediate callback");
                            done.complete(null);
                        } catch (Throwable failure) { done.completeExceptionally(failure); }
                    });
                    GenerationLightBarrier.awaitNeighborhood(world, ax, az); done.join();
                    assertMixedOwners(c, world, inputs, new ChunkPos(ax - 1, az));
                    c.assertTrue(provider.get(LightType.BLOCK).getLightLevel(newEmitter) == 15, "Wrapper immediate repair retains the actual emitter after native solve");
                })));
        steps.add(once(release));
        var guarded = new java.util.ArrayList<Step>();
        for (var step : steps) guarded.add(() -> {
            try { return step.run(); }
            catch (Exception | Error failure) { release.run(); throw failure; }
        });
        run(c, guarded);
    }

    private static void assertMixedOwners(TestContext c, ServerWorld world, Map<Long, Chunk> owners, ChunkPos donor) {
        for (var owner : owners.values()) {
            var pos = owner.getPos();
            // This two-argument LightSourceView lookup reads the most advanced already
            // published holder future. It neither requests a new status nor reloads an owner.
            var actual = world.getChunkManager().getChunk(pos.x, pos.z);
            if (actual instanceof WrapperProtoChunk wrapper) actual = wrapper.getWrappedChunk();
            c.assertTrue(actual == owner, "mixed fixture lost its installed native owner at " + pos
                    + ": expected=" + owner + ", actual=" + actual);
            if (pos.equals(donor)) {
                c.assertTrue(owner instanceof net.minecraft.world.chunk.WorldChunk full
                                && full.getLevelType() == net.minecraft.server.world.ChunkLevelType.FULL,
                        "mixed donor must retain its original non-ticking FULL33 owner at " + pos);
            } else {
                c.assertTrue(owner instanceof net.minecraft.world.chunk.ProtoChunk && !(owner instanceof WrapperProtoChunk)
                                && owner.getStatus() == ChunkStatus.INITIALIZE_LIGHT,
                        "mixed halo must retain INITIALIZE_LIGHT without FULL promotion at " + pos + ": " + owner.getStatus());
            }
        }
    }

    private static void releaseOnCompletion(TestContext context, Runnable release) {
        try {
            // Unlike addInstantFinalTask (a success clause), a native listener also sees
            // tick-limit failures. Match RebaseHarness's pinned TestContext owner access.
            var field = TestContext.class.getDeclaredField("test"); field.setAccessible(true);
            var state = (net.minecraft.test.GameTestState)field.get(context);
            state.addListener(new net.minecraft.test.TestListener() {
                @Override public void onStarted(net.minecraft.test.GameTestState test) { }
                @Override public void onPassed(net.minecraft.test.GameTestState test) { release.run(); }
                @Override public void onFailed(net.minecraft.test.GameTestState test) { release.run(); }
            });
        } catch (ReflectiveOperationException failure) { throw new IllegalStateException(failure); }
    }

    private static void batchSet(ServerWorld world, Chunk owner, BlockPos at, BlockState value) {
        if (owner instanceof net.minecraft.world.chunk.WorldChunk) set(world, at, value);
        else owner.setBlockState(at, value, false);
    }
    private static net.minecraft.world.chunk.light.LightingProvider batchOracle(ServerWorld world, Map<Long, Chunk> sourceChunks) {
        return batchOracle(world, sourceChunks, null);
    }
    private static net.minecraft.world.chunk.light.LightingProvider batchOracle(ServerWorld world, Map<Long, Chunk> sourceChunks,
            dev.kyoki.unbound.pager.mc.CanonicalSkyDomain.Domain domain) {
        // The oracle owns every block palette and surface map. Solving it must never
        // rewrite the real holders' cutoffs while native checks are still queued.
        var chunks = new LinkedHashMap<Long, Chunk>();
        var biomes = world.getRegistryManager().get(net.minecraft.registry.RegistryKeys.BIOME);
        for (var source : sourceChunks.values()) {
            var copy = new net.minecraft.world.chunk.ProtoChunk(source.getPos(), net.minecraft.world.chunk.UpgradeData.NO_UPGRADE_DATA,
                    net.minecraft.world.HeightLimitView.create(source.getBottomY(), source.getHeight()), biomes, null);
            for (int i = 0; i < copy.countVerticalSections(); i++) {
                var original = source.getSection(i).getBlockStateContainer();
                var blocks = ((dev.kyoki.unbound.worldgen.GenerationPaletteAccess<BlockState>)original).unbound$independentCopy();
                copy.getSectionArray()[i] = new net.minecraft.world.chunk.ChunkSection(blocks, copy.getSection(i).getBiomeContainer());
            }
            if (domain == null) copy.refreshSurfaceY();
            chunks.put(copy.getPos().toLong(), copy);
        }
        var first = chunks.values().iterator().next();
        var view = new net.minecraft.world.BlockView() {
            @Override public int getBottomY() { return first.getBottomY(); }
            @Override public int getHeight() { return first.getHeight(); }
            @Override public net.minecraft.block.entity.BlockEntity getBlockEntity(BlockPos pos) { return null; }
            @Override public BlockState getBlockState(BlockPos pos) {
                var owner = chunks.get(ChunkPos.toLong(pos.getX() >> 4, pos.getZ() >> 4));
                return owner == null ? Blocks.BEDROCK.getDefaultState() : owner.getBlockState(pos);
            }
            @Override public net.minecraft.fluid.FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
        };
        var source = new net.minecraft.world.chunk.ChunkProvider() {
            @Override public net.minecraft.world.chunk.light.LightSourceView getChunk(int x, int z) { return chunks.get(ChunkPos.toLong(x, z)); }
            @Override public net.minecraft.world.BlockView getWorld() { return view; }
        };
        var provider = new net.minecraft.world.chunk.light.LightingProvider(source, true, true);
        if (domain != null) for (var chunk : chunks.values()) {
            dev.kyoki.unbound.pager.mc.CanonicalSkyDomain.install(provider, chunk, domain);
            chunk.refreshSurfaceY();
        }
        for (var chunk : chunks.values()) for (int i = 0; i < chunk.countVerticalSections(); i++) if (!chunk.getSection(i).isEmpty())
            provider.setSectionStatus(net.minecraft.util.math.ChunkSectionPos.from(chunk.getPos(), chunk.sectionIndexToCoord(i)), false);
        while (provider.hasUpdates()) provider.doLightUpdates();
        for (var chunk : chunks.values()) provider.propagateLight(chunk.getPos());
        provider.doLightUpdates(); while (provider.hasUpdates()) provider.doLightUpdates();
        return provider;
    }
    private static void queueDirect(net.minecraft.world.chunk.light.LightingProvider to,
            net.minecraft.world.chunk.light.LightingProvider from, Chunk chunk) {
        for (int y = to.getBottomY(); y < to.getTopY(); y++) for (LightType type : LightType.values()) {
            var section = net.minecraft.util.math.ChunkSectionPos.from(chunk.getPos(), y);
            var data = new net.minecraft.world.chunk.ChunkNibbleArray(
                    dev.kyoki.unbound.worldgen.GenerationLightSerialization.effectiveSection(from.get(type), type, chunk.getPos(), y));
            ((net.minecraft.world.chunk.light.ChunkLightProvider<?, ?>)to.get(type)).enqueueSectionData(section.asLong(), data);
        }
    }

    private static BlockState lichen() {
        return Blocks.GLOW_LICHEN.getDefaultState().with(Properties.UP, true).with(Properties.WATERLOGGED, true);
    }
    private static BlockPos pos(int x, int y, int z) { return new BlockPos(CX * 16 + x, y, CZ * 16 + z); }
    private static int light(ServerWorld world, BlockPos at) { return world.getLightLevel(LightType.BLOCK, at); }
    private static void set(ServerWorld world, BlockPos at, BlockState state) {
        world.setBlockState(at, state, Block.NOTIFY_LISTENERS | Block.FORCE_STATE);
    }

    /** Every possible level15 source that could affect the observed boundary cell lies in this finite domain. */
    private static Map<BlockPos, BlockState> influence(BlockPos center) {
        Map<BlockPos, BlockState> result = new LinkedHashMap<>();
        for (int y = -15; y <= 15; y++) for (int z = -15; z <= 15; z++) for (int x = -15; x <= 15; x++)
            if (Math.abs(x) + Math.abs(y) + Math.abs(z) <= 15) result.put(center.add(x, y, z), null);
        return result;
    }

    private static void unloadLighting(ServerLightingProvider provider, ChunkPos pos) {
        try {
            var method = ServerLightingProvider.class.getDeclaredMethod("updateChunkStatus", ChunkPos.class);
            method.setAccessible(true); method.invoke(provider, pos);
        } catch (IllegalAccessException | NoSuchMethodException failure) { throw new IllegalStateException(failure); }
        catch (InvocationTargetException failure) { throw new IllegalStateException(failure.getCause()); }
    }
}
