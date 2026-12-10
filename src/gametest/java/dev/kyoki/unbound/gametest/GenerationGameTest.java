package dev.kyoki.unbound.gametest;

import static dev.kyoki.unbound.gametest.RebaseHarness.*;

import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.frame.RebaseEngine;
import dev.kyoki.unbound.perf.NativeGenerationProbe;
import dev.kyoki.unbound.spatial.SimulationOrigin;
import dev.kyoki.unbound.spatial.FrameConstants;
import dev.kyoki.unbound.state.PositionShifter;
import dev.kyoki.unbound.worldgen.LogicalChunkGenerator;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.HeightLimitView;
import net.minecraft.world.ChunkSerializer;
import net.minecraft.world.World;
import net.minecraft.world.chunk.WorldChunk;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.chunk.UpgradeData;

/** Real registered generators, real FULL chunks; never compare a previously saved copy to itself. */
public class GenerationGameTest implements FabricGameTest {
    static final RegistryKey<World> A = key("testgena"), B = key("testgenb");
    static final List<RegistryKey<World>> MAGNITUDES = List.of(key("testgenmag0"), key("testgenmag1"), key("testgenmag2"));
    static RegistryKey<World> key(String name) { return RegistryKey.of(RegistryKeys.WORLD, new Identifier("unbound", name)); }
    static ServerWorld world(TestContext c, RegistryKey<World> key) {
        ServerWorld world = c.getWorld().getServer().getWorld(key);
        c.assertTrue(world != null, "missing generation test dimension " + key.getValue());
        return world;
    }

    /** Ignore only wall-clock simulation metadata; keep blocks, biomes, light, BEs, ticks, heightmaps and structures. */
    static NbtCompound generated(ServerWorld world, int cx, int cz) {
        // FULL is earlier than makeChunkTickable's post-processing (vanilla ThreadedAnvilChunkStorage:653-658).
        // Put both snapshots at the same lifecycle point; execute the queue instead of deleting it from the evidence.
        for (int z = cz - 1; z <= cz + 1; z++) for (int x = cx - 1; x <= cx + 1; x++) world.getChunk(x, z);
        WorldChunk chunk = world.getChunk(cx, cz);
        chunk.runPostProcessing();
        GenerationLightBarrier.awaitNeighborhood(world, cx, cz);
        world.disableTickSchedulers(chunk);
        NbtCompound nbt = ChunkSerializer.serialize(world, chunk);
        PositionShifter.shiftChunk(nbt, Math.multiplyExact(-cx, 16), Math.multiplyExact(-cz, 16));
        nbt.remove("LastUpdate");
        nbt.remove("InhabitedTime");
        return nbt;
    }

    static void compare(TestContext c, NbtCompound a, NbtCompound b, String at) {
        List<String> different = new ArrayList<>();
        for (String key : a.getKeys()) if (!java.util.Objects.equals(a.get(key), b.get(key))) different.add(key);
        for (String key : b.getKeys()) if (!a.contains(key)) different.add(key);
        if (!different.isEmpty()) {
            try {
                java.nio.file.Path dir = java.nio.file.Path.of("generation-diffs", Integer.toUnsignedString(at.hashCode()));
                java.nio.file.Files.createDirectories(dir);
                java.nio.file.Files.writeString(dir.resolve("a.snbt"), a.toString());
                java.nio.file.Files.writeString(dir.resolve("b.snbt"), b.toString());
            } catch (java.io.IOException e) { throw new java.io.UncheckedIOException(e); }
        }
        c.assertTrue(different.isEmpty(), at + ": generated NBT differs in " + different);
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void genCarverSettingsLeaveUnopenedBiomeDonorsCold(TestContext c) {
        if (skip(c, "genCarverSettingsLeaveUnopenedBiomeDonorsCold", "single", "verify")) return;
        ServerWorld world = world(c, A);
        var generator = (LogicalChunkGenerator)world.getChunkManager().getChunkGenerator();
        var context = generator.context(new FrameState(generator.context().frame().origin(), BigInteger.ZERO));
        var source = new dev.kyoki.unbound.worldgen.GenerationRawSource(generator, world, context);
        var pos = new ChunkPos(2213, -2286);
        var actual = carveSettingsFixture(c, world, context, source, pos, false);
        var expected = carveSettingsFixture(c, world, context, source, pos, true);

        var step = net.minecraft.world.gen.GenerationStep.Carver.AIR;
        c.assertTrue(java.util.Arrays.equals(actual.getOrCreateCarvingMask(step).getMask(), expected.getOrCreateCarvingMask(step).getMask()),
                "native carvers retain the exact mask when only their settings lookup bypasses unopened donors");
        var block = new net.minecraft.util.math.BlockPos.Mutable();
        for (int y = actual.getBottomY(); y < actual.getTopY(); y++) {
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    block.set(pos.getStartX() + x, y, pos.getStartZ() + z);
                    if (actual.getBlockState(block) != expected.getBlockState(block))
                        throw new AssertionError("Native carvers changed block output at " + block);
                }
            }
        }
        c.complete();
    }

    private static ProtoChunk carveSettingsFixture(TestContext c, ServerWorld world, dev.kyoki.unbound.worldgen.GenerationContext context,
            dev.kyoki.unbound.worldgen.GenerationRawSource source, ChunkPos pos, boolean primeControl) {
        var generator = context.generator();
        var biomes = world.getRegistryManager().get(RegistryKeys.BIOME);
        var chunk = new ProtoChunk(pos, UpgradeData.NO_UPGRADE_DATA, generator.generationBand(), biomes, null);
        var block = new net.minecraft.util.math.BlockPos.Mutable();
        for (int y = chunk.getBottomY(); y <= 96; y++) {
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    block.set(pos.getStartX() + x, y, pos.getStartZ() + z);
                    chunk.setBlockState(block, net.minecraft.block.Blocks.STONE.getDefaultState(), false);
                }
            }
        }
        chunk.setStatus(ChunkStatus.SURFACE);

        // Both runs exercise the stock carve loop inside the actual canonical raw-source scope.
        // The control has already accessed every donor through the ordinary chunk lookup.
        try {
            var type = dev.kyoki.unbound.worldgen.GenerationRawSource.class;
            var scoped = type.getDeclaredMethod("scoped", java.util.function.Supplier.class);
            var region = type.getDeclaredMethod("region", ProtoChunk.class, ChunkStatus.class, int.class, boolean.class);
            scoped.setAccessible(true);
            region.setAccessible(true);
            java.util.function.Supplier<ProtoChunk> carve = () -> {
                var measurement = NativeGenerationProbe.begin(world, pos.x, pos.z);
                try {
                    var nativeRegion = (net.minecraft.world.ChunkRegion)region.invoke(source, chunk, ChunkStatus.NOISE, 0, true);
                    if (primeControl) {
                        for (int x = pos.x - 8; x <= pos.x + 8; x++)
                            for (int z = pos.z - 8; z <= pos.z + 8; z++) nativeRegion.getChunk(x, z);
                    }
                    generator.carve(nativeRegion, world.getSeed(), generator.noise(context), nativeRegion.getBiomeAccess(),
                            world.getStructureAccessor().forRegion(nativeRegion), chunk, net.minecraft.world.gen.GenerationStep.Carver.AIR);
                    var opened = measurement.result().getAsJsonObject("private_biomes_chunk_calls");
                    c.assertTrue(opened.size() == (primeControl ? 8 : 0),
                            "only the control must open all eight exact BIOMES donors: " + opened);
                    return chunk;
                } catch (ReflectiveOperationException failure) {
                    throw new IllegalStateException("Cannot exercise the native raw carver region", failure);
                } finally {
                    NativeGenerationProbe.end(measurement);
                }
            };
            return (ProtoChunk)scoped.invoke(source, carve);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Cannot enter the native raw carver scope", failure);
        }
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void genNativeCarvingCoverageMatchesMask(TestContext c) {
        if (skip(c, "genNativeCarvingCoverageMatchesMask", "single", "verify")) return;
        var world = world(c, A);
        var generator = (LogicalChunkGenerator)world.getChunkManager().getChunkGenerator();
        var context = generator.context(new FrameState(generator.context().frame().origin(), BigInteger.ZERO));
        var source = new dev.kyoki.unbound.worldgen.GenerationRawSource(generator, world, context);
        int attempted = 0, oreWitnesses = 0, dungeonOpenings = 0;
        for (var pos : List.of(new ChunkPos(2213, -2286), new ChunkPos(4605, 4093))) {
            var probe = NativeGenerationProbe.begin(world, pos.x, pos.z);
            dev.kyoki.unbound.worldgen.NativeCarvingCoverage.Plan plan;
            var floorWitnesses = new java.util.ArrayList<BlockPos>();
            var dungeonWitnesses = new java.util.ArrayList<BlockPos>();
            try {
                plan = source.planCarving(pos.x, pos.z).orElseThrow();
                for (int y : new int[]{-64, -57, -24, 7, 31, 192}) {
                    var point = pos.getBlockPos(15, y, 5);
                    if (source.provesTerrain(point, dev.kyoki.unbound.worldgen.NativeTerrainProof.Question.ORE_FLOOR))
                        floorWitnesses.add(point);
                    if (source.provesTerrain(point, dev.kyoki.unbound.worldgen.NativeTerrainProof.Question.DUNGEON_OPENING))
                        dungeonWitnesses.add(point);
                }
            } finally { NativeGenerationProbe.end(probe); }
            c.assertTrue(!probe.stages.containsKey("private_noise"), "sparse predicates never start full native NOISE");
            var expected = source.snapshot(pos.x, pos.z).instantiate();
            for (var point : floorWitnesses)
                c.assertTrue(expected.getBlockState(point).blocksMovement(), "ore proof matches completed CARVERS at " + point);
            for (var point : dungeonWitnesses)
                c.assertTrue(!expected.getBlockState(point).isSolid(), "dungeon proof matches completed CARVERS at " + point);
            oreWitnesses += floorWitnesses.size();
            dungeonOpenings += dungeonWitnesses.size();
            var mask = expected.getOrCreateCarvingMask(net.minecraft.world.gen.GenerationStep.Carver.AIR);
            // Select a real uncarved native opening, then require the independent sparse
            // path to prove at least one without relying on the full-stage sample as input.
            for (int y = -60, probes = 0; y <= 32 && probes < 12 && dungeonOpenings == 0; y += 3) {
                for (int i = 0; i < 256; i++) {
                    int x = i & 15, z = i >> 4;
                    var point = pos.getBlockPos(x, y, z);
                    var state = expected.getBlockState(point);
                    if (state.isSolid() || mask.get(x, y, z) || mask.get(x, y + 1, z)
                            || state.isAir() && expected.getBlockState(point.up()).isAir()) continue;
                    probes++;
                    if (source.provesTerrain(point, dev.kyoki.unbound.worldgen.NativeTerrainProof.Question.DUNGEON_OPENING))
                        dungeonOpenings++;
                    break;
                }
            }
            attempted += source.context().withPhysicalY(() -> source.context().call(() -> {
                int count = 0;
                for (int y = expected.getBottomY(); y < expected.getTopY(); y++) {
                    for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) {
                        int worldX = pos.getStartX() + x, worldZ = pos.getStartZ() + z;
                        boolean actualAttempt = mask.get(x, y, z);
                        if (actualAttempt) count++;
                        if (plan.attempted(worldX, y, worldZ) != actualAttempt)
                            throw new AssertionError("Native AIR mask differs at " + worldX + "," + y + "," + worldZ);
                        boolean hitOrAbove = actualAttempt || y < expected.getTopY() - 1 && mask.get(x, y + 1, z);
                        if (plan.mayWrite(worldX, y, worldZ) != hitOrAbove)
                            throw new AssertionError("Downward repair coverage differs at " + worldX + "," + y + "," + worldZ);
                    }
                }
                return count;
            }));
        }
        c.assertTrue(attempted > 0, "actual control has nonempty native geometry");
        c.assertTrue(oreWitnesses > 0, "the sparse proof actually certifies native ore floors");
        c.assertTrue(dungeonOpenings > 0, "the sparse proof actually certifies a native dungeon rejection");
        System.out.printf("UNBOUND_NATIVE_TERRAIN_WITNESSES: ore=%d dungeon=%d%n", oreWitnesses, dungeonOpenings);
        c.complete();
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void genNativePopulationRequestsLightOnlyOnDemand(TestContext c) {
        if (skip(c, "genNativePopulationRequestsLightOnlyOnDemand", "single", "verify")) return;
        ServerWorld world = world(c, key("testgenstartszero"));
        var generator = (LogicalChunkGenerator)world.getChunkManager().getChunkGenerator();
        var source = generator.context(new FrameState(generator.context().frame().origin(), BigInteger.ZERO));
        var noCreatures = new ChunkPos(2360, -2370);
        var unusedCalls = new java.util.concurrent.atomic.AtomicInteger();
        var emptyTerrain = populationTerrain(world, noCreatures, net.minecraft.world.biome.BiomeKeys.THE_VOID);
        var empty = dev.kyoki.unbound.worldgen.CanonicalPopulation.generate(generator, world, source,
                emptyTerrain, noCreatures, () -> {
                    unusedCalls.incrementAndGet();
                    throw new AssertionError("an empty native CREATURE pool must not request source LIGHT");
                });
        var emptyControl = populationTerrain(world, noCreatures, net.minecraft.world.biome.BiomeKeys.THE_VOID);
        var expectedEmpty = dev.kyoki.unbound.worldgen.CanonicalPopulation.generate(generator, world, source,
                emptyControl, noCreatures);
        c.assertTrue(empty.equals(expectedEmpty) && empty.isEmpty() && unusedCalls.get() == 0,
                "actual native no-creature population must preserve eager output without LIGHT");

        var lazyEmptyTerrain = populationTerrain(world, noCreatures, net.minecraft.world.biome.BiomeKeys.THE_VOID);
        var emptyOwners = new java.util.HashSet<Long>();
        var lazyEmpty = dev.kyoki.unbound.worldgen.CanonicalPopulation.generateNativeSource(generator, world, source,
                lazyEmptyTerrain.get(noCreatures.toLong()), key -> {
                    c.assertTrue(key != noCreatures.toLong() && emptyOwners.add(key),
                            "the ready population center and previously read owners must not be rebuilt");
                    return lazyEmptyTerrain.get(key);
                }, () -> { throw new AssertionError("empty lazy native population must not request LIGHT"); });
        c.assertTrue(lazyEmpty.equals(expectedEmpty) && emptyOwners.size() < 8,
                "empty native population reads its actual biome owner without eagerly completing all eight FEATURES neighbors");

        // Exercise the actual native population's corner Voronoi lookup, not a direct helper call.
        ChunkPos corner = null; ChunkPos selected = null; ChunkPos inside = null;
        for (int offset = 0; offset < 64 && (corner == null || inside == null); offset++) {
            var candidate = new ChunkPos(2450 + offset, -2470);
            var owner = populationBiomeOwner(world, source, candidate);
            if (candidate.equals(owner)) inside = candidate;
            else { corner = candidate; selected = owner; }
        }
        c.assertTrue(corner != null && selected != null && inside != null, "bounded native jitter points must include center and neighboring biome owners");
        var cornerTerrain = populationTerrain(world, corner, net.minecraft.world.biome.BiomeKeys.THE_VOID);
        var cornerBiomes = new java.util.HashSet<Long>();
        var cornerFeatures = new java.util.HashSet<Long>();
        var cornerResult = dev.kyoki.unbound.worldgen.CanonicalPopulation.generateNativeSource(generator, world, source,
                cornerTerrain.get(corner.toLong()), key -> {
                    cornerFeatures.add(key);
                    throw new AssertionError("a biome-only native corner read must not promote neighboring FEATURES");
                }, true, key -> {
                    c.assertTrue(cornerBiomes.add(key), "each native biome palette is resolved only once");
                    return populationBiomes(world, cornerTerrain.get(key));
                }, () -> { throw new AssertionError("empty corner population must not request LIGHT"); });
        c.assertTrue(cornerResult.isEmpty() && cornerFeatures.isEmpty() && cornerBiomes.equals(java.util.Set.of(selected.toLong())),
                "the actual native corner biome lookup resolves exactly its BIOMES owner, with zero FEATURES or LIGHT demand");
        var fallbackTerrain = populationTerrain(world, corner, net.minecraft.world.biome.BiomeKeys.THE_VOID);
        var fallbackFeatures = new java.util.HashSet<Long>();
        var fallbackResult = dev.kyoki.unbound.worldgen.CanonicalPopulation.generateNativeSource(generator, world, source,
                fallbackTerrain.get(corner.toLong()), key -> {
                    fallbackFeatures.add(key); return fallbackTerrain.get(key);
                }, false, key -> { throw new AssertionError("an unknown feature graph must retain merged biome reads"); },
                () -> { throw new AssertionError("empty custom-fallback population must not request LIGHT"); });
        c.assertTrue(fallbackResult.equals(cornerResult) && fallbackFeatures.equals(java.util.Set.of(selected.toLong())),
                "a false native-graph proof retains the original merged FEATURES lookup and native output");
        var insideTerrain = populationTerrain(world, inside, net.minecraft.world.biome.BiomeKeys.THE_VOID);
        var insideResult = dev.kyoki.unbound.worldgen.CanonicalPopulation.generateNativeSource(generator, world, source,
                insideTerrain.get(inside.toLong()), key -> { throw new AssertionError("a loaded center must not promote a neighbor"); },
                true, key -> { throw new AssertionError("an already-loaded FEATURES palette wins over BIOMES demand"); },
                () -> { throw new AssertionError("empty loaded-center population must not request LIGHT"); });
        c.assertTrue(insideResult.isEmpty(), "already-observed FEATURES palettes preserve the actual native no-creature output");

        boolean lightRead = false;
        for (int offset = 0; offset < 64 && !lightRead; offset++) {
            var center = new ChunkPos(2380 + offset, -2370);
            var terrain = populationTerrain(world, center, net.minecraft.world.biome.BiomeKeys.PLAINS);
            var requests = new java.util.concurrent.atomic.AtomicInteger();
            var actual = dev.kyoki.unbound.worldgen.CanonicalPopulation.generate(generator, world, source,
                    terrain, center, () -> {
                        requests.incrementAndGet();
                        return dev.kyoki.unbound.worldgen.CanonicalLighting.solveProvider(center, terrain, generator.hasSkyLight());
                    });
            if (requests.get() == 0) continue; // The unchanged native random loop also legitimately skips population.
            c.assertTrue(requests.get() == 1, "all native light accesses share one demand-owned provider");
            var control = populationTerrain(world, center, net.minecraft.world.biome.BiomeKeys.PLAINS);
            var expected = dev.kyoki.unbound.worldgen.CanonicalPopulation.generate(generator, world, source,
                    control, center);
            c.assertTrue(!actual.isEmpty(), "the source fixture must exercise actual native animal creation");
            c.assertTrue(expected.equals(actual), "native animal NBT and ordering must match eager source LIGHT exactly");

            var sunny = populationTerrain(world, center, net.minecraft.world.biome.BiomeKeys.PLAINS);
            var sunnyRequests = new java.util.concurrent.atomic.AtomicInteger();
            var direct = dev.kyoki.unbound.worldgen.CanonicalPopulation.generateNativeSource(generator, world, source,
                    sunny, center, () -> {
                        sunnyRequests.incrementAndGet();
                        throw new AssertionError("direct native SKY15 must not demand the private three-by-three LIGHT solve");
                    });
            c.assertTrue(!direct.isEmpty() && direct.equals(expected) && sunnyRequests.get() == 0,
                    "actual sunlit animals preserve eager native NBT/order with zero fallback light solves");

            var lazySunnyTerrain = populationTerrain(world, center, net.minecraft.world.biome.BiomeKeys.PLAINS);
            var authored = new NbtCompound(); authored.putString("id", "minecraft:pig");
            authored.putString("unbound_test_existing", "population baseline");
            lazySunnyTerrain.values().forEach(owner -> owner.addEntity(authored.copy()));
            var sunnyOwners = new java.util.HashSet<Long>();
            var lazySunny = dev.kyoki.unbound.worldgen.CanonicalPopulation.generateNativeSource(generator, world, source,
                    lazySunnyTerrain.get(center.toLong()), key -> {
                        c.assertTrue(key != center.toLong() && sunnyOwners.add(key),
                                "native biome/collision/entity reads resolve each exact FEATURES owner once");
                        return lazySunnyTerrain.get(key);
                    }, true, key -> populationBiomes(world, lazySunnyTerrain.get(key)),
                    () -> { throw new AssertionError("sunlit lazy native population must not request LIGHT"); });
            c.assertTrue(!lazySunny.isEmpty() && lazySunny.equals(expected),
                    "actual lazy-source animals preserve eager native NBT and Z/X owner ordering exactly");
            c.assertTrue(lazySunnyTerrain.values().stream().allMatch(owner -> owner.getEntities().contains(authored)),
                    "lazy owner snapshots must preserve authored entity NBT without returning it as new animals");

            var shaded = populationCanopy(world, center);
            var shadedControl = populationCanopy(world, center);
            var expectedShade = dev.kyoki.unbound.worldgen.CanonicalPopulation.generate(generator, world, source, shadedControl, center);
            var shadeRequests = new java.util.concurrent.atomic.AtomicInteger();
            net.minecraft.world.chunk.light.LightingProvider[] shadeLight = new net.minecraft.world.chunk.light.LightingProvider[1];
            var actualShade = dev.kyoki.unbound.worldgen.CanonicalPopulation.generateNativeSource(generator, world, source,
                    shaded, center, () -> {
                        shadeRequests.incrementAndGet();
                        shadeLight[0] = dev.kyoki.unbound.worldgen.CanonicalLighting.solveProvider(center, shaded, generator.hasSkyLight());
                        return shadeLight[0];
                    });
            c.assertTrue(shadeRequests.get() == 1 && shadeLight[0] != null,
                    "actual native animal predicates beneath leaves retain exactly one lazy fallback LIGHT solve");
            c.assertTrue(shadeLight[0].getLight(center.getBlockPos(8, 32, 8), 0) <= 8,
                    "the independent native canopy field is actually too dark for ordinary animal spawning");
            c.assertTrue(actualShade.equals(expectedShade), "shadowed native animal NBT/order remains identical to the eager light oracle");

            var lazyShadedTerrain = populationCanopy(world, center);
            var lazyShadeRequests = new java.util.concurrent.atomic.AtomicInteger();
            var lazyShade = dev.kyoki.unbound.worldgen.CanonicalPopulation.generateNativeSource(generator, world, source,
                    lazyShadedTerrain.get(center.toLong()), lazyShadedTerrain::get, true,
                    key -> populationBiomes(world, lazyShadedTerrain.get(key)), () -> {
                        lazyShadeRequests.incrementAndGet();
                        return dev.kyoki.unbound.worldgen.CanonicalLighting.solveProvider(center, lazyShadedTerrain, generator.hasSkyLight());
                    });
            c.assertTrue(lazyShadeRequests.get() == 1 && lazyShade.equals(expectedShade),
                    "shadowed lazy-source population retains the same complete three-by-three LIGHT fallback and native output");
            lightRead = true;
        }
        c.assertTrue(lightRead, "bounded native population seeds must exercise the animal light predicate");
        c.complete();
    }

    private static ChunkPos populationBiomeOwner(ServerWorld world, dev.kyoki.unbound.worldgen.GenerationContext source, ChunkPos center) {
        var selected = new java.util.concurrent.atomic.AtomicReference<ChunkPos>();
        var biome = world.getRegistryManager().get(RegistryKeys.BIOME).entryOf(net.minecraft.world.biome.BiomeKeys.THE_VOID);
        var access = new net.minecraft.world.biome.source.BiomeAccess((x, y, z) -> {
            selected.set(new ChunkPos(net.minecraft.world.biome.source.BiomeCoords.toChunk(x),
                    net.minecraft.world.biome.source.BiomeCoords.toChunk(z)));
            return biome;
        }, net.minecraft.world.biome.source.BiomeAccess.hashSeed(world.getSeed()));
        source.call(() -> source.withPhysicalY(() -> access.getBiome(center.getStartPos()
                .withY(source.generator().generationBand().getTopY() - 1))));
        return java.util.Objects.requireNonNull(selected.get());
    }

    private static ProtoChunk populationBiomes(ServerWorld world, ProtoChunk source) {
        var biomes = world.getRegistryManager().get(RegistryKeys.BIOME);
        var result = new ProtoChunk(source.getPos(), UpgradeData.NO_UPGRADE_DATA,
                HeightLimitView.create(source.getBottomY(), source.getHeight()), biomes, null);
        result.populateBiomes((x, y, z, ignored) -> source.getBiomeForNoiseGen(x, y, z),
                world.getChunkManager().getNoiseConfig().getMultiNoiseSampler());
        result.setStatus(ChunkStatus.BIOMES);
        return result;
    }

    private static java.util.Map<Long, ProtoChunk> populationCanopy(ServerWorld world, ChunkPos center) {
        var result = populationTerrain(world, center, net.minecraft.world.biome.BiomeKeys.PLAINS);
        var leaves = net.minecraft.block.Blocks.OAK_LEAVES.getDefaultState().with(net.minecraft.state.property.Properties.PERSISTENT, true);
        for (var chunk : result.values()) for (int y = 40; y <= 46; y++)
            for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++)
                chunk.setBlockState(chunk.getPos().getBlockPos(x, y, z), leaves, false);
        return result;
    }

    private static java.util.Map<Long, ProtoChunk> populationTerrain(ServerWorld world, ChunkPos center,
            net.minecraft.registry.RegistryKey<net.minecraft.world.biome.Biome> biomeKey) {
        var biomes = world.getRegistryManager().get(RegistryKeys.BIOME);
        var biome = biomes.entryOf(biomeKey);
        var terrain = new java.util.LinkedHashMap<Long, ProtoChunk>();
        for (int z = center.z - 1; z <= center.z + 1; z++) for (int x = center.x - 1; x <= center.x + 1; x++) {
            var pos = new ChunkPos(x, z);
            var chunk = new ProtoChunk(pos, UpgradeData.NO_UPGRADE_DATA, HeightLimitView.create(0, 64), biomes, null);
            chunk.populateBiomes((bx, by, bz, ignored) -> biome, world.getChunkManager().getNoiseConfig().getMultiNoiseSampler());
            for (int dz = 0; dz < 16; dz++) for (int dx = 0; dx < 16; dx++)
                chunk.setBlockState(pos.getBlockPos(dx, 31, dz), net.minecraft.block.Blocks.GRASS_BLOCK.getDefaultState(), false);
            chunk.setStatus(ChunkStatus.FEATURES);
            net.minecraft.world.Heightmap.populateHeightmaps(chunk, ChunkStatus.FEATURES.getHeightmapTypes());
            terrain.put(pos.toLong(), chunk);
        }
        return terrain;
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void genProjectedBiomesSurviveCacheEvictionBeforeNoise(TestContext c) {
        if (skip(c, "genProjectedBiomesSurviveCacheEvictionBeforeNoise", "single", "verify")) return;
        ServerWorld world = world(c, key("testgenbiomespill"));
        var generator = (LogicalChunkGenerator)world.getChunkManager().getChunkGenerator();
        var captured = generator.context();
        var center = new ChunkPos(1810, -1820);
        var biomes = world.getRegistryManager().get(RegistryKeys.BIOME);
        var recipients = new ArrayList<ProtoChunk>();
        var displacement = new ArrayList<ProtoChunk>();
        for (int z = center.z - 1; z <= center.z + 1; z++) for (int x = center.x - 1; x <= center.x + 1; x++) {
            var chunk = new ProtoChunk(new ChunkPos(x, z), UpgradeData.NO_UPGRADE_DATA, world, biomes, null);
            chunk.setStatus(ChunkStatus.STRUCTURE_REFERENCES);
            chunk.setBlockState(chunk.getPos().getBlockPos(1, 330, 1), net.minecraft.block.Blocks.GOLD_BLOCK.getDefaultState(), false);
            recipients.add(chunk);
        }
        // More distinct completed owners than the unchanged 64-entry BIOMES cache can retain.
        for (int i = 0; i < 72; i++) {
            var chunk = new ProtoChunk(new ChunkPos(4000 + i, -4100), UpgradeData.NO_UPGRADE_DATA, world, biomes, null);
            chunk.setStatus(ChunkStatus.STRUCTURE_REFERENCES); displacement.add(chunk);
        }
        java.util.function.Function<ProtoChunk, net.minecraft.nbt.NbtList> blocks = chunk -> {
            var sections = ChunkSerializer.serialize(world, chunk).getList("sections", 10).copy();
            for (var section : sections) ((NbtCompound)section).remove("biomes");
            return sections;
        };
        var originalBlocks = recipients.stream().map(blocks).toList();
        var initialSections = new ArrayList<net.minecraft.nbt.NbtList>();
        java.util.function.BiFunction<ChunkStatus, List<ProtoChunk>, CompletableFuture<Void>> runStages = (status, chunks) -> {
            CompletableFuture<Void> sequence = CompletableFuture.completedFuture(null);
            for (var chunk : chunks) sequence = sequence.thenCompose(ignored -> captured.call(() ->
                    status.runGenerationTask(net.minecraft.util.Util.getMainWorkerExecutor(), world, generator,
                            world.getStructureTemplateManager(), world.getChunkManager().getLightingProvider(),
                            result -> CompletableFuture.completedFuture(com.mojang.datafixers.util.Either.left(result)), List.<Chunk>of(chunk)))
                    .thenAccept(result -> {
                        if (result.left().orElse(null) != chunk) throw new IllegalStateException("Native stage returned another recipient");
                    }));
            return sequence;
        };
        CompletableFuture<?>[] task = new CompletableFuture<?>[1];
        NativeGenerationProbe.Measurement[] measurement = new NativeGenerationProbe.Measurement[1];
        java.util.function.BiConsumer<ChunkStatus, List<ProtoChunk>> start = (status, chunks) -> {
            var current = NativeGenerationProbe.begin(world, center.x, center.z); measurement[0] = current;
            task[0] = runStages.apply(status, chunks).whenComplete((ignored, failure) -> NativeGenerationProbe.end(current));
        };
        run(c, List.of(
                once(() -> {
                    calm(world.getServer());
                    c.assertTrue(world.getBottomY() == -768 && world.getHeight() == 1536
                                    && generator.projectedBiomes(captured, recipients.get(4)),
                            "fixture must use the actual paged projected native-band path");
                    start.accept(ChunkStatus.BIOMES, recipients);
                }),
                until(() -> task[0].isDone()),
                once(() -> {
                    task[0].join();
                    var observed = measurement[0].result();
                    var calls = observed.getAsJsonObject("private_biomes_chunk_calls");
                    c.assertTrue(calls.size() == 9 && calls.entrySet().stream().allMatch(entry -> entry.getValue().getAsInt() == 1)
                                    && observed.getAsJsonObject("private_noise_chunk_calls").size() == 0,
                            "first public BIOMES tasks must build exactly nine BIOMES owners, never terrain: " + observed);
                    for (int i = 0; i < recipients.size(); i++) {
                        var chunk = recipients.get(i);
                        c.assertTrue(chunk.getStatus() == ChunkStatus.BIOMES && originalBlocks.get(i).equals(blocks.apply(chunk)),
                                "native BIOMES status must complete without changing public blocks");
                        initialSections.add(ChunkSerializer.serialize(world, chunk).getList("sections", 10).copy());
                    }
                    start.accept(ChunkStatus.BIOMES, displacement);
                }),
                until(() -> task[0].isDone()),
                once(() -> {
                    task[0].join();
                    var observed = measurement[0].result();
                    var calls = observed.getAsJsonObject("private_biomes_chunk_calls");
                    c.assertTrue(calls.size() == 72 && calls.entrySet().stream().allMatch(entry -> entry.getValue().getAsInt() == 1)
                                    && observed.getAsJsonObject("private_noise_chunk_calls").size() == 0
                                    && displacement.stream().allMatch(chunk -> chunk.getStatus() == ChunkStatus.BIOMES),
                            "distinct BIOMES-only tasks must exceed the cache without promoting any terrain: " + observed);
                    start.accept(ChunkStatus.NOISE, List.of(recipients.get(4)));
                }),
                until(() -> task[0].isDone()),
                once(() -> {
                    task[0].join();
                    var observed = measurement[0].result();
                    var noise = observed.getAsJsonObject("private_noise_chunk_calls");
                    c.assertTrue(noise.size() == 1 && noise.has(center.x + "," + center.z)
                                    && noise.get(center.x + "," + center.z).getAsInt() == 1,
                            "actual target NOISE must prepare exactly its own source terrain: " + observed);
                    c.assertTrue(observed.getAsJsonObject("private_biomes_chunk_calls").size() == 0,
                            "completed immutable BIOMES must not replay after cache eviction: " + observed);
                    for (int i = 0; i < recipients.size(); i++) {
                        var chunk = recipients.get(i);
                        c.assertTrue(chunk.getStatus() == (i == 4 ? ChunkStatus.NOISE : ChunkStatus.BIOMES),
                                "real native stage statuses must remain exact for every recipient");
                        c.assertTrue(initialSections.get(i).equals(ChunkSerializer.serialize(world, chunk).getList("sections", 10)),
                                "spill/replay must preserve the first nine public biome palettes and blocks independently");
                    }
                })));
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void genProjectedNoisePreparesOnlyOwnNativeSource(TestContext c) {
        if (skip(c, "genProjectedNoisePreparesOnlyOwnNativeSource", "single", "verify")) return;
        ServerWorld world = world(c, key("testgenstartszero"));
        var generator = (LogicalChunkGenerator)world.getChunkManager().getChunkGenerator();
        var live = generator.context().frame();
        // A captured chart different from the live frame must survive asynchronous native admission.
        var captured = generator.context(new FrameState(new SimulationOrigin(live.origin().space(),
                live.origin().sectorX().add(BigInteger.ONE), live.origin().sectorZ()), BigInteger.ZERO));
        var extension = generator.context(new FrameState(captured.frame().origin(), BigInteger.TEN.pow(100).negate()));
        var biomes = world.getRegistryManager().get(RegistryKeys.BIOME);
        var pos = new ChunkPos(1710, -1720);
        var projected = new ProtoChunk(pos, UpgradeData.NO_UPGRADE_DATA, HeightLimitView.create(-768, 1536), biomes, null);
        projected.setStatus(ChunkStatus.BIOMES);
        projected.setBlockState(pos.getBlockPos(1, 330, 1), net.minecraft.block.Blocks.GOLD_BLOCK.getDefaultState(), false);
        var extensionOnly = new ProtoChunk(new ChunkPos(pos.x + 1, pos.z), UpgradeData.NO_UPGRADE_DATA,
                HeightLimitView.create(-768, 1536), biomes, null);
        extensionOnly.setStatus(ChunkStatus.BIOMES);
        var nativeBand = new ProtoChunk(new ChunkPos(pos.x + 2, pos.z), UpgradeData.NO_UPGRADE_DATA,
                generator.generationBand(), biomes, null);
        nativeBand.setStatus(ChunkStatus.BIOMES);
        CompletableFuture<?>[] task = new CompletableFuture<?>[1];
        NativeGenerationProbe.Measurement[] measurement = new NativeGenerationProbe.Measurement[1];
        net.minecraft.nbt.NbtList[] originalSections = new net.minecraft.nbt.NbtList[1];
        java.util.function.BiConsumer<dev.kyoki.unbound.worldgen.GenerationContext, ProtoChunk> start = (context, chunk) -> {
            measurement[0] = NativeGenerationProbe.begin(world, chunk.getPos().x, chunk.getPos().z);
            task[0] = context.call(() -> ChunkStatus.NOISE.runGenerationTask(Runnable::run, world, generator,
                    world.getStructureTemplateManager(), world.getChunkManager().getLightingProvider(),
                    result -> CompletableFuture.completedFuture(com.mojang.datafixers.util.Either.left(result)), List.<Chunk>of(chunk)))
                    .whenComplete((result, failure) -> NativeGenerationProbe.end(measurement[0]));
        };
        run(c, List.of(
                once(() -> {
                    calm(world.getServer());
                    c.assertTrue(generator.projectedBiomes(captured, projected), "fixture must use a fresh projected native-band recipient");
                    originalSections[0] = ChunkSerializer.serialize(world, projected).getList("sections", 10).copy();
                    start.accept(captured, projected);
                }),
                until(() -> task[0].isDone()),
                once(() -> {
                    task[0].join();
                    var counts = measurement[0].result().getAsJsonObject("private_noise_chunk_calls");
                    c.assertTrue(counts.size() == 1 && counts.has(pos.x + "," + pos.z)
                                    && counts.get(pos.x + "," + pos.z).getAsInt() == 1,
                            "native NOISE must complete only its own private source, without warming a CARVERS halo: " + measurement[0].result());
                    c.assertTrue(projected.getStatus() == ChunkStatus.NOISE, "the native future still publishes the actual NOISE status");
                    c.assertTrue(originalSections[0].equals(ChunkSerializer.serialize(world, projected).getList("sections", 10)),
                            "preparing immutable source terrain must not mutate the public recipient's blocks or biomes");
                    start.accept(captured, projected);
                }),
                until(() -> task[0].isDone()),
                once(() -> {
                    task[0].join();
                    c.assertTrue(!measurement[0].stages.containsKey("private_noise"),
                            "the completed native NOISE future must leave its own CARVERS stage ready for reuse");
                    c.assertTrue(generator.projectedBiomes(extension, extensionOnly)
                                    && generator.nativeStratum().physicalBand(extension.frame().verticalOrigin(),
                                            extensionOnly.getBottomY(), extensionOnly.getTopY()).isEmpty(),
                            "the symbolic negative-Y control must be extension terrain with no native band");
                    start.accept(extension, extensionOnly);
                }),
                until(() -> task[0].isDone()),
                once(() -> {
                    task[0].join();
                    c.assertTrue(!measurement[0].stages.containsKey("private_noise")
                                    && java.util.Arrays.stream(extensionOnly.getSectionArray()).allMatch(section -> section.isEmpty()),
                            "extension-only NOISE must not generate an excluded native source band");
                    c.assertTrue(!generator.projectedBiomes(captured, nativeBand), "the native-height control must retain ordinary generation");
                    start.accept(captured, nativeBand);
                }),
                until(() -> task[0].isDone()),
                once(() -> {
                    task[0].join();
                    c.assertTrue(!measurement[0].stages.containsKey("private_noise")
                                    && java.util.Arrays.stream(nativeBand.getSectionArray()).anyMatch(section -> !section.isEmpty()),
                            "ordinary native NOISE must still populate its recipient directly");
                })));
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void genProjectedFeaturesDeferUntilMerge(TestContext c) {
        if (skip(c, "genProjectedFeaturesDeferUntilMerge", "single", "verify")) return;
        // A detached recipient avoids a native FEATURES ticket rounding up to INITIALIZE_LIGHT.
        // The actual native task still performs its heightmaps, cleanup and status publication.
        ServerWorld world = world(c, key("testgenstartszero"));
        var generator = (LogicalChunkGenerator)world.getChunkManager().getChunkGenerator();
        var pos = new ChunkPos(1700, -1700);
        var chunk = new ProtoChunk(pos, UpgradeData.NO_UPGRADE_DATA, HeightLimitView.create(-768, 1536),
                world.getRegistryManager().get(RegistryKeys.BIOME), null);
        chunk.setStatus(ChunkStatus.CARVERS);
        CompletableFuture<?>[] featureTask = new CompletableFuture<?>[1];
        NativeGenerationProbe.Measurement[] features = new NativeGenerationProbe.Measurement[1];
        run(c, List.of(
                once(() -> {
                    calm(world.getServer());
                    c.assertTrue(generator.projectedBiomes(generator.context(), chunk), "fixture must exercise a fresh projected recipient");
                    features[0] = NativeGenerationProbe.begin(world, pos.x, pos.z);
                    featureTask[0] = ChunkStatus.FEATURES.runGenerationTask(Runnable::run, world, generator,
                            world.getStructureTemplateManager(), world.getChunkManager().getLightingProvider(),
                            result -> CompletableFuture.completedFuture(com.mojang.datafixers.util.Either.left(result)), List.<Chunk>of(chunk))
                            .whenComplete((result, failure) -> NativeGenerationProbe.end(features[0]));
                }),
                until(() -> featureTask[0].isDone()),
                once(() -> {
                    featureTask[0].join();
                    var privateNoise = features[0].stages.get("private_noise");
                    c.assertTrue(privateNoise == null || privateNoise.get() == 0,
                            "public FEATURES must not eagerly reconstruct private terrain: " + features[0].result());
                    c.assertTrue(chunk.getStatus() == ChunkStatus.FEATURES && !chunk.getHeightmaps().isEmpty(),
                            "native FEATURES must still complete its actual status and heightmap work");
                    c.assertTrue(java.util.Arrays.stream(chunk.getSectionArray()).allMatch(section -> section.isEmpty()),
                            "public FEATURES is not the projected terrain publication barrier");
                    var merged = NativeGenerationProbe.begin(world, pos.x, pos.z);
                    try {
                        generator.finalizeFeatures(chunk);
                        c.assertTrue(java.util.Arrays.stream(chunk.getSectionArray()).anyMatch(section -> !section.isEmpty()),
                                "the production merge must materialize actual canonical terrain after deferred FEATURES");
                        var generated = merged.stages.get("private_noise");
                        c.assertTrue(generated != null && generated.get() > 0,
                                "this fresh recipient must execute its real private generation at the merge barrier");
                    } finally { NativeGenerationProbe.end(merged); }
                })));
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void genFrameSmoke(TestContext c) {
        if (skip(c, "genFrameSmoke", "single", "verify")) return;
        ServerWorld a = world(c, A), b = world(c, B);
        NbtCompound[] initial = new NbtCompound[1];
        NbtCompound[] translated = new NbtCompound[1];
        List<String>[] entities = new List[1];
        CompletableFuture<RebaseEngine.Result>[] move = new CompletableFuture[1];
        run(c, List.of(
                once(() -> { calm(a.getServer()); initial[0] = generated(a, 13, 17); }),
                until(() -> entitiesReady(a, 13, 17)),
                once(() -> { entities[0] = GeneratedEntitySnapshot.capture(a, 13, 17); move[0] = engine(b).request(b, 1, -1, 0); }),
                until(() -> move[0].isDone()),
                once(() -> {
                    c.assertTrue(move[0].join().ok(), "frame shift failed: " + move[0].join().message());
                    translated[0] = generated(b, 13 - FrameConstants.SECTOR_CHUNKS, 17 + FrameConstants.SECTOR_CHUNKS);
                }),
                until(() -> entitiesReady(b, 13 - FrameConstants.SECTOR_CHUNKS, 17 + FrameConstants.SECTOR_CHUNKS)),
                once(() -> {
                    compare(c, initial[0], translated[0], "one fresh FULL chunk in two frames");
                    compareEntities(c, entities[0], GeneratedEntitySnapshot.capture(b, 13 - FrameConstants.SECTOR_CHUNKS, 17 + FrameConstants.SECTOR_CHUNKS), "one fresh FULL chunk in two frames");
                })));
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void genFeatureProbe(TestContext c) {
        if (skip(c, "genFeatureProbe", "single", "verify")) return;
        ServerWorld a = world(c, A), b = world(c, B);
        int x = 1012, z = 1015, bx = x - FrameConstants.SECTOR_CHUNKS, bz = z + FrameConstants.SECTOR_CHUNKS;
        NbtCompound[] chunks = new NbtCompound[2];
        CompletableFuture<RebaseEngine.Result>[] move = new CompletableFuture[1];
        run(c, List.of(
                once(() -> { calm(a.getServer()); GenerationStageProbe.arm(a, x, z, b, bx, bz); move[0] = engine(b).request(b, 1, -1, 0); }),
                until(() -> move[0].isDone()),
                once(() -> {
                    c.assertTrue(move[0].join().ok(), "probe frame transaction failed");
                    chunks[0] = generated(a, x, z); chunks[1] = generated(b, bx, bz);
                }),
                until(() -> entitiesReady(a, x, z) && entitiesReady(b, bx, bz)),
                once(() -> {
                    GenerationStageProbe.stop();
                    compare(c, chunks[0], chunks[1], "feature probe");
                    compareEntities(c, GeneratedEntitySnapshot.capture(a, x, z), GeneratedEntitySnapshot.capture(b, bx, bz), "feature probe");
                })));
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void genMagnitudes(TestContext c) {
        if (skip(c, "genMagnitudes", "single", "verify")) return;
        List<Step> steps = new ArrayList<>();
        for (int power : new int[]{0, 6, 9, 12, 30}) for (int sign : power == 0 ? new int[]{1} : new int[]{-1, 1}) {
            BigInteger coordinate = (power == 0 ? BigInteger.ZERO : BigInteger.TEN.pow(power)).multiply(BigInteger.valueOf(sign));
            BigInteger sector = coordinate.divide(BigInteger.valueOf(FrameConstants.SECTOR_BLOCKS));
            int local = coordinate.subtract(sector.multiply(BigInteger.valueOf(FrameConstants.SECTOR_BLOCKS))).intValueExact();
            NbtCompound[] first = new NbtCompound[1];
            List<String>[] initialEntities = new List[1];
            for (int run = 0; run < 3; run++) {
                int iteration = run;
                // Independent dimension stores guarantee each run GENERATES the chunk, rather than reading run 0 from the pager.
                ServerWorld world = world(c, MAGNITUDES.get(run));
                BigInteger offset = BigInteger.valueOf(run);
                FrameState target = new FrameState(new SimulationOrigin(state(world).space(), sector.add(offset), sector.subtract(offset)), BigInteger.ZERO);
                CompletableFuture<RebaseEngine.Result>[] moved = new CompletableFuture[1];
                int cx = Math.floorDiv(local, 16) - run * FrameConstants.SECTOR_CHUNKS;
                int cz = Math.floorDiv(local, 16) + run * FrameConstants.SECTOR_CHUNKS;
                steps.add(once(() -> moved[0] = engine(world).requestUnoccupied(world, target)));
                steps.add(until(() -> moved[0].isDone()));
                steps.add(once(() -> {
                    c.assertTrue(moved[0].join().ok(), "magnitude frame shift: " + moved[0].join().message());
                    NbtCompound sample = generated(world, cx, cz);
                    if (iteration == 0) first[0] = sample;
                    else compare(c, first[0], sample, "10^" + power + " sign " + sign + " run " + iteration);
                }));
                steps.add(until(() -> entitiesReady(world, cx, cz)));
                steps.add(once(() -> {
                    List<String> sample = GeneratedEntitySnapshot.capture(world, cx, cz);
                    if (iteration == 0) initialEntities[0] = sample;
                    else compareEntities(c, initialEntities[0], sample, "entities at 10^" + power + " sign " + sign + " run " + iteration);
                }));
            }
        }
        run(c, steps);
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void genFrameIndependent(TestContext c) {
        if (skip(c, "genFrameIndependent", "single", "verify")) return;
        ServerWorld a = world(c, A), b = world(c, B);
        CompletableFuture<RebaseEngine.Result>[] moved = new CompletableFuture[1];
        int[] permutation = java.util.stream.IntStream.range(0, 1024).toArray();
        java.util.Random random = new java.util.Random(20261029);
        for (int i = permutation.length - 1; i > 0; i--) {
            int j = random.nextInt(i + 1), n = permutation[i]; permutation[i] = permutation[j]; permutation[j] = n;
        }
        int[] count = {0};
        boolean[] prepared = {false};
        run(c, List.of(
                once(() -> { calm(a.getServer()); moved[0] = engine(b).request(b, 1, -1, 0); }),
                until(() -> moved[0].isDone()),
                once(() -> c.assertTrue(moved[0].join().ok(), "frame selection failed: " + moved[0].join().message())),
                () -> {
                    if (count[0] == 1000) return true;
                    int sample = permutation[count[0]], x = 1000 + sample % 32, z = 1000 + sample / 32;
                    int bx = x - FrameConstants.SECTOR_CHUNKS, bz = z + FrameConstants.SECTOR_CHUNKS;
                    if (!prepared[0]) {
                        compare(c, generated(a, x, z), generated(b, bx, bz), "frame sample " + count[0]);
                        prepared[0] = true;
                        return false;
                    }
                    if (!entitiesReady(a, x, z) || !entitiesReady(b, bx, bz)) return false;
                    compareEntities(c, GeneratedEntitySnapshot.capture(a, x, z), GeneratedEntitySnapshot.capture(b, bx, bz), "frame entities " + count[0]);
                    prepared[0] = false;
                    count[0]++;
                    if (count[0] % 50 == 0) dev.kyoki.unbound.Unbound.LOGGER.info("P4.1 generated {} / 1000 chunk pairs", count[0]);
                    return false; // One pair per tick lets vanilla retire old working-set tickets.
                }));
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void genBorderOverlap(TestContext c) {
        if (skip(c, "genBorderOverlap", "single", "verify")) return;
        ServerWorld a = world(c, key("testgenbordera")), b = world(c, key("testgenborderb"));
        int side = dev.kyoki.unbound.spatial.GenerationAtlas.TILE_BLOCKS;
        BigInteger sectors = BigInteger.valueOf(side / FrameConstants.SECTOR_BLOCKS);
        BigInteger[] tiles = {BigInteger.ZERO, BigInteger.ONE.negate(), BigInteger.TEN.pow(12).divide(BigInteger.valueOf(side)),
                BigInteger.TEN.pow(30).negate().divide(BigInteger.valueOf(side))};
        List<Step> steps = new ArrayList<>();
        for (int chart = 0; chart < tiles.length; chart++) {
            boolean corner = chart == 3, xBoundary = chart != 1;
            BigInteger tx = tiles[chart], tz = tiles[chart].negate();
            FrameState right = new FrameState(new SimulationOrigin(state(b).space(), tx.multiply(sectors), tz.multiply(sectors)), BigInteger.ZERO);
            FrameState left = new FrameState(new SimulationOrigin(state(a).space(),
                    tx.subtract(xBoundary ? BigInteger.ONE : BigInteger.ZERO).multiply(sectors),
                    tz.subtract(!xBoundary || corner ? BigInteger.ONE : BigInteger.ZERO).multiply(sectors)), BigInteger.ZERO);
            CompletableFuture<RebaseEngine.Result>[] move = new CompletableFuture[2];
            steps.add(once(() -> { calm(a.getServer()); move[0] = engine(a).requestUnoccupied(a, left); move[1] = engine(b).requestUnoccupied(b, right); }));
            steps.add(until(() -> move[0].isDone() && move[1].isDone()));
            steps.add(once(() -> c.assertTrue(move[0].join().ok() && move[1].join().ok(), "border working-set transaction failed")));
            int[][] columns = corner ? new int[][]{{-1, -1}, {-1, 0}, {0, -1}, {0, 0}}
                    : xBoundary ? new int[][]{{-1, 2048}, {0, 2048}} : new int[][]{{2048, -1}, {2048, 0}};
            for (int[] column : columns) {
                int bx = column[0], bz = column[1];
                int ax = bx + (xBoundary ? side / 16 : 0), az = bz + (!xBoundary || corner ? side / 16 : 0);
                String at = "server border chart " + chart + " chunk " + bx + "," + bz;
                NbtCompound[] data = new NbtCompound[2];
                steps.add(once(() -> { data[0] = generated(a, ax, az); data[1] = generated(b, bx, bz); }));
                steps.add(until(() -> entitiesReady(a, ax, az) && entitiesReady(b, bx, bz)));
                steps.add(once(() -> {
                    compare(c, data[0], data[1], at);
                    compareEntities(c, GeneratedEntitySnapshot.capture(a, ax, az), GeneratedEntitySnapshot.capture(b, bx, bz), at);
                    dev.kyoki.unbound.Unbound.LOGGER.info("P4.3 generated overlap matched: {}", at);
                }));
            }
        }
        run(c, steps);
    }

    static boolean entitiesReady(ServerWorld world, int x, int z) {
        // Refresh the FULL ticket while yielding ticks for the asynchronous entity-load queue.
        world.getChunkManager().getChunkFutureSyncOnMainThread(x, z, net.minecraft.world.chunk.ChunkStatus.FULL, true);
        return GeneratedEntitySnapshot.ready(world, x, z);
    }

    static void compareEntities(TestContext c, List<String> a, List<String> b, String at) {
        if (!a.equals(b)) {
            try {
                var dir = java.nio.file.Path.of("generation-diffs", Integer.toUnsignedString(at.hashCode()));
                java.nio.file.Files.createDirectories(dir);
                java.nio.file.Files.write(dir.resolve("entities-a.snbt"), a);
                java.nio.file.Files.write(dir.resolve("entities-b.snbt"), b);
            } catch (java.io.IOException e) { throw new java.io.UncheckedIOException(e); }
        }
        c.assertTrue(a.equals(b), at + ": generated entities differ (" + a.size() + " vs " + b.size() + "; raw NBT retained in generation-diffs)");
    }
}
