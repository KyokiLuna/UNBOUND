package dev.kyoki.unbound.gametest;

import static dev.kyoki.unbound.gametest.RebaseHarness.*;
import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.frame.RebaseEngine;
import dev.kyoki.unbound.perf.NativeGenerationProbe;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.FrameConstants;
import dev.kyoki.unbound.worldgen.LogicalChunkGenerator;
import dev.kyoki.unbound.worldgen.ExtensionInventory;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.biome.v1.BiomeModifications;
import net.fabricmc.fabric.api.biome.v1.BiomeSelectors;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Blocks;
import net.minecraft.fluid.Fluids;
import net.minecraft.registry.RegistryKey;
import net.minecraft.server.world.ChunkTicketType;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.WorldSavePath;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.WorldChunk;
import net.minecraft.world.gen.GenerationStep;
import net.minecraft.world.gen.placementmodifier.PlacementModifierType;

/** Fabric assignments to a datapack biome, with an identical unpopulated terrain control. */
public final class RegisteredPatchGameTest implements ModInitializer, FabricGameTest {
    private static final Identifier FOREIGN = new Identifier("unbound_test", "valley/deep");
    private static final Identifier BOARD = new Identifier("unbound_test", "valley/board");
    private static final Identifier EMBERS = new Identifier("unbound_test", "valley/embers");
    private static final RegistryKey<Biome> CAVERN = biome("cavern");
    private static final RegistryKey<Biome> EXCLUDED = biome("excluded");
    private static RegistryKey<Biome> biome(String id) {
        return RegistryKey.of(RegistryKeys.BIOME, new Identifier("unbound_test", id));
    }

    @Override public void onInitialize() {
        String only = System.getProperty("unbound.test.only", "");
        if (!only.isBlank() && !List.of(only.split(",")).contains("genRegisteredExtensionPatchFull")) return;
        for (String name : List.of("extension_test_ore", "extension_test_patch"))
            BiomeModifications.addFeature(BiomeSelectors.includeByKey(CAVERN), GenerationStep.Feature.UNDERGROUND_ORES,
                    RegistryKey.of(RegistryKeys.PLACED_FEATURE, new Identifier("unbound_test", name)));
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void genRegisteredExtensionPatchFull(TestContext c) {
        if (skip(c, "genRegisteredExtensionPatchFull", "single", "write", "verify")) return;
        boolean verify = phase().equals("verify");
        var worlds = new ArrayList<ServerWorld>();
        for (String id : List.of("testpatcha", "testpatchb", "testpatchcontrol"))
            worlds.add(GenerationGameTest.world(c, GenerationGameTest.key(id)));
        var foreign = GenerationGameTest.world(c, RegistryKey.of(RegistryKeys.WORLD, FOREIGN));
        worlds.add(foreign);
        c.assertTrue(RebaseEngine.isUnbound(foreign) && engine(foreign).frameOf(foreign) != null
                && state(foreign).space().value().equals(FOREIGN.toString()),
                "foreign registry key owns a logical frame independently of its shared sampling salt");
        c.assertTrue(!RebaseEngine.isUnbound(c.getWorld().getServer().getOverworld()),
                "native harness remains independent of enrolled dimensions");
        var steps = new ArrayList<Step>();
        steps.add(once(() -> calm(c.getWorld().getServer())));
        var frames = new ArrayList<FrameState>();
        for (var world : worlds) {
            var offset = world == worlds.get(1) ? ExactInteger.ONE : ExactInteger.ZERO;
            var frame = FrameState.zero(state(world).space()).moved(offset, offset.negate(), ExactInteger.ONE.negate());
            frames.add(frame);
            if (verify) steps.add(once(() -> c.assertTrue(state(world).equals(frame), "saved extension frame survived restart")));
            else move(c, steps, world, frame);
        }
        var reference = new ArrayList<String>();
        var marker = c.getWorld().getServer().getSavePath(WorldSavePath.ROOT).resolve("extension-patch.txt");
        steps.add(once(() -> {
            var actual = inspect(c, worlds, !verify);
            try {
                if (verify) {
                    var saved = Files.readAllLines(marker);
                    c.assertTrue(!saved.get(0).equals(Long.toString(ProcessHandle.current().pid()))
                            && saved.subList(1, saved.size()).equals(actual), "new JVM reopened the complete write set");
                } else {
                    reference.addAll(actual);
                    for (var world : worlds) world.save(null, true, false);
                    Files.writeString(marker, ProcessHandle.current().pid() + "\n" + String.join("\n", actual) + "\n");
                }
            } catch (IOException ex) { throw new UncheckedIOException(ex); }
        }));
        if (!verify) {
            var a = worlds.get(0);
            move(c, steps, a, FrameState.zero(state(a).space()));
            move(c, steps, foreign, FrameState.zero(state(foreign).space()));
            steps.add(once(() -> c.assertTrue(a.getChunkManager().getWorldChunk(31, 37) == null,
                    "old frame holders were evicted")));
            steps.add(once(() -> c.assertTrue(foreign.getChunkManager().getWorldChunk(31, 37) == null,
                    "foreign holders were evicted independently")));
            move(c, steps, a, frames.get(0));
            move(c, steps, foreign, frames.get(3));
            steps.add(once(() -> c.assertTrue(reference.equals(inspect(c, worlds, false)), "return after eviction")));
        }
        var board = GenerationGameTest.world(c, RegistryKey.of(RegistryKeys.WORLD, BOARD));
        var below = FrameState.zero(state(board).space()).moved(ExactInteger.ZERO, ExactInteger.ZERO, ExactInteger.parse("-10^30"));
        if (!verify) move(c, steps, board, below);
        steps.add(once(() -> {
            c.assertTrue(state(board).equals(below), "negative checkerboard frame across restart");
            var probe = NativeGenerationProbe.begin(board, 13, 17);
            net.minecraft.nbt.NbtCompound generated;
            try { generated = GenerationGameTest.generated(board, 13, 17); }
            finally { NativeGenerationProbe.end(probe); }
            c.assertTrue(verify ? probe.targetNoise.get() == 0 : probe.targetNoise.get() > 0,
                    "checkerboard must load saved terrain on restart");
            var positions = VerticalTerrainGameTest.glowstone(c, board, 13, 17);
            var ticks = VerticalTerrainGameTest.springs(c, board, 13, 17, generated);
            var fires = VerticalTerrainGameTest.fires(c, board, 13, 17);
            var mushrooms = VerticalTerrainGameTest.mushrooms(c, board, 13, 17);
            var flora = VerticalTerrainGameTest.flora(c, board, 13, 17, true);
            var pillars = VerticalTerrainGameTest.pillars(c, board, 13, 17, true);
            var vines = VerticalTerrainGameTest.vines(c, board, 13, 17, true);
            var fungi = VerticalTerrainGameTest.hugeFungi(c, board, 13, 17, true);
            var savedFungi = marker.resolveSibling("extension-board-fungi.txt");
            var savedVines = marker.resolveSibling("extension-board-vines.txt");
            var savedPillars = marker.resolveSibling("extension-board-pillars.txt");
            var savedFlora = marker.resolveSibling("extension-board-flora.txt");
            var savedCaps = marker.resolveSibling("extension-board-mushrooms.txt");
            var savedFires = marker.resolveSibling("extension-fire.txt");
            var savedTicks = marker.resolveSibling("extension-springs.txt");
            var saved = marker.resolveSibling("extension-glowstone.txt");
            try {
                if (verify) {
                    c.assertTrue(Files.readAllLines(saved).equals(positions), "saved checkerboard glowstone positions");
                    c.assertTrue(Files.readAllLines(savedCaps).equals(mushrooms), "saved checkerboard mushrooms");
                    c.assertTrue(Files.readAllLines(savedFungi).equals(fungi), "saved huge fungus stems, caps and shroomlights");
                    c.assertTrue(Files.readAllLines(savedVines).equals(vines), "saved wart, vine bodies and tip ages");
                    c.assertTrue(Files.readAllLines(savedPillars).equals(pillars), "saved basalt shafts in natural air");
                    c.assertTrue(Files.readAllLines(savedFlora).equals(flora), "saved checkerboard plants and ground");
                    c.assertTrue(Files.readAllLines(savedFires).equals(fires), "saved checkerboard fire states and positions");
                    c.assertTrue(Files.readAllLines(savedTicks).equals(ticks), "saved checkerboard spring tick order");
                } else {
                    Files.write(savedCaps, mushrooms, java.nio.file.StandardOpenOption.CREATE_NEW);
                    Files.write(savedFungi, fungi, java.nio.file.StandardOpenOption.CREATE_NEW);
                    Files.write(savedVines, vines, java.nio.file.StandardOpenOption.CREATE_NEW);
                    Files.write(savedPillars, pillars, java.nio.file.StandardOpenOption.CREATE_NEW);
                    Files.write(savedFlora, flora, java.nio.file.StandardOpenOption.CREATE_NEW);
                    Files.write(savedFires, fires, java.nio.file.StandardOpenOption.CREATE_NEW);
                    Files.write(savedTicks, ticks, java.nio.file.StandardOpenOption.CREATE_NEW);
                    board.save(null, true, false);
                    Files.write(saved, positions, java.nio.file.StandardOpenOption.CREATE_NEW);
                }
            } catch (IOException ex) { throw new UncheckedIOException(ex); }
        }));
        if (verify) steps.add(new SpringFlow(c, board, new ChunkPos(13, 17)));
        // In addition to the checkerboard's biome surfaces, an independent datapack
        // assigns a host vein before an unfamiliar placement of the native soul patch.
        var embers = GenerationGameTest.world(c, RegistryKey.of(RegistryKeys.WORLD, EMBERS));
        var above = FrameState.zero(state(embers).space()).moved(ExactInteger.ZERO, ExactInteger.ZERO, ExactInteger.parse("10^30"));
        if (!verify) move(c, steps, embers, above);
        steps.add(once(() -> {
            c.assertTrue(state(embers).equals(above), "positive fixed-biome frame across restart");
            var probe = NativeGenerationProbe.begin(embers, 13, 17);
            try { GenerationGameTest.generated(embers, 13, 17); }
            finally { NativeGenerationProbe.end(probe); }
            c.assertTrue(verify ? probe.targetNoise.get() == 0 : probe.targetNoise.get() > 0,
                    "ember fixture must load its saved terrain after restart");
            var fires = VerticalTerrainGameTest.fires(c, embers, 13, 17);
            c.assertTrue(fires.stream().anyMatch(line -> line.endsWith(" soul")), "no natural soul fire on generated soil");
            var mushrooms = VerticalTerrainGameTest.mushrooms(c, embers, 13, 17);
            c.assertTrue(mushrooms.stream().anyMatch(line -> line.endsWith(" red"))
                    && mushrooms.stream().anyMatch(line -> line.endsWith(" brown")), "both mushroom routes must produce blocks");
            var savedCaps = marker.resolveSibling("extension-ember-mushrooms.txt");
            var saved = marker.resolveSibling("extension-embers.txt");
            try {
                if (verify) {
                    c.assertTrue(Files.readAllLines(savedCaps).equals(mushrooms), "saved mushroom locations, types and light");
                    c.assertTrue(Files.readAllLines(saved).equals(fires), "saved soul and ordinary fire");
                } else {
                    Files.write(savedCaps, mushrooms, java.nio.file.StandardOpenOption.CREATE_NEW);
                    embers.save(null, true, false);
                    Files.write(saved, fires, java.nio.file.StandardOpenOption.CREATE_NEW);
                }
            } catch (IOException ex) { throw new UncheckedIOException(ex); }
        }));
        run(c, steps);
    }

    /** Allow actual server ticks only after the saved source and queue comparisons. */
    private static final class SpringFlow implements Step {
        private static final ChunkTicketType<ChunkPos> TICKET = ChunkTicketType.create(
                "unbound_test_spring_flow", java.util.Comparator.comparingLong(ChunkPos::toLong));
        private record Outlet(BlockPos source, BlockPos destination) { }
        private final TestContext test;
        private final ServerWorld world;
        private final ChunkPos center;
        private final List<Outlet> outlets = new ArrayList<>();
        private int attempts;

        SpringFlow(TestContext test, ServerWorld world, ChunkPos center) {
            this.test = test;
            this.world = world;
            this.center = center;
        }

        private void locate() {
            var chunk = world.getChunk(center.x, center.z);
            var cursor = new BlockPos.Mutable();
            for (int y = chunk.getBottomY() + 1; y < chunk.getTopY() - 1; y++)
                for (int z = 1; z < 15; z++) for (int x = 1; x < 15; x++) {
                    cursor.set(center.getStartX() + x, y, center.getStartZ() + z);
                    if (!chunk.getFluidState(cursor).isOf(Fluids.LAVA)) continue;
                    BlockPos opening = null;
                    int count = 0;
                    for (var direction : Direction.values()) {
                        var neighbor = cursor.offset(direction);
                        if (direction != Direction.UP && chunk.getBlockState(neighbor).isAir()) {
                            opening = neighbor;
                            count++;
                        }
                    }
                    if (count != 1) continue;
                    test.assertTrue(world.getFluidTickScheduler().isQueued(cursor, Fluids.LAVA),
                            "world queue missing spring at " + cursor);
                    outlets.add(new Outlet(cursor.toImmutable(), opening));
                }
            test.assertTrue(!outlets.isEmpty(), "fixture needs a naturally open interior spring");
        }

        @Override public boolean run() {
            var manager = world.getChunkManager();
            if (attempts == 0) {
                locate();
                manager.addTicket(TICKET, center, 1, center);
            }
            boolean waiting = false;
            try {
                test.assertTrue(++attempts <= 200, "spring tick timeout, outlets=" + outlets.size());
                if (!manager.isTickingFutureReady(center.toLong())) { waiting = true; return false; }
                int flowing = 0;
                for (var outlet : outlets) {
                    test.assertTrue(world.getFluidState(outlet.source()).isOf(Fluids.LAVA), "spring source lost " + outlet);
                    var next = world.getFluidState(outlet.destination());
                    if (next.isEmpty()) continue;
                    test.assertTrue(next.isOf(Fluids.FLOWING_LAVA)
                            && world.getFluidTickScheduler().isQueued(outlet.destination(), Fluids.FLOWING_LAVA),
                            "natural spring did not schedule flowing lava " + outlet);
                    flowing++;
                }
                if (flowing == 0) { waiting = true; return false; }
                test.assertTrue(flowing == outlets.size(), "partial natural flow " + flowing + "/" + outlets.size());
                System.out.println("UNBOUND_SPRING_FLOW outlets=" + outlets.size() + " flowing=" + flowing + " polls=" + attempts);
                return true;
            } finally {
                if (!waiting) manager.removeTicket(TICKET, center, 1, center);
            }
        }
    }

    private static void move(TestContext c, List<Step> steps, ServerWorld world, FrameState frame) {
        var future = new java.util.concurrent.atomic.AtomicReference<CompletableFuture<RebaseEngine.Result>>();
        steps.add(once(() -> future.set(engine(world).requestUnoccupied(world, frame))));
        steps.add(until(() -> future.get().isDone()));
        steps.add(once(() -> c.assertTrue(future.get().join().ok() && state(world).equals(frame), "extension frame committed")));
    }

    private static String inventory(TestContext c, ServerWorld world, LogicalChunkGenerator generator, RegistryKey<Biome> key) {
        var placed = world.getRegistryManager().get(RegistryKeys.PLACED_FEATURE);
        var biome = world.getRegistryManager().get(RegistryKeys.BIOME).entryOf(key);
        var settings = generator.getGenerationSettings(biome);
        var steps = settings.getFeatures();
        var unassigned = placed.entryOf(RegistryKey.of(RegistryKeys.PLACED_FEATURE,
                new Identifier("unbound_test", "unassigned_test_ore")));
        c.assertTrue(!settings.isFeatureAllowed(unassigned.value()), "unassigned ore is registered but absent from " + key);
        var actual = new ArrayList<LogicalChunkGenerator.ExtensionPlacement>();
        for (int step = 0; step < steps.size(); step++) {
            for (var entry : steps.get(step)) {
                var id = entry.getKey().orElseThrow();
                c.assertTrue(placed.entryOf(id).value() == entry.value(), "stale placement " + id);
                boolean filtered = entry.value().placementModifiers().stream()
                        .anyMatch(modifier -> modifier.getType() == PlacementModifierType.BIOME);
                actual.add(new LogicalChunkGenerator.ExtensionPlacement(step, Optional.of(id.getValue()), filtered));
            }
        }
        List<LogicalChunkGenerator.ExtensionPlacement> expected = key.equals(EXCLUDED) ? List.of()
                : List.of("extension_test_ore", "extension_test_patch").stream()
                .map(name -> new LogicalChunkGenerator.ExtensionPlacement(GenerationStep.Feature.UNDERGROUND_ORES.ordinal(),
                        Optional.of(new Identifier("unbound_test", name)), true)).toList();
        c.assertTrue(actual.equals(expected), "unexpected live biome assignments for " + key + ": " + actual);
        var plan = generator.extensionPlacements().orElseThrow();
        c.assertTrue(plan.equals(actual), "bound placements disagree with biome slots in " + world.getRegistryKey() + ": " + plan);
        var report = generator.extensionInventory().orElseThrow();
        c.assertTrue(report.dimension().equals(world.getRegistryKey().getValue().toString())
                && report.biomes().equals(List.of(key.getValue().toString()))
                && report.assignments().size() == expected.size(), "dimension, biome and live assignment count");
        c.assertTrue(report.nodes().stream().anyMatch(n -> "unbound_test:unassigned_test_ore".equals(n.key())),
                "unassigned ore remains visible to the inventory");
        for (int i = 0; i < expected.size(); i++) {
            var slot = report.assignments().get(i);
            var node = report.nodes().get(slot.node());
            c.assertTrue(slot.biome() == 0 && slot.index() == i && slot.step() == expected.get(i).step()
                    && slot.recipe() != null && slot.recipe() == i && slot.reason() == null
                    && expected.get(i).key().orElseThrow().toString().equals(node.key())
                    && node.key().equals(slot.seedKey()), "selected placement provenance " + i);
            if (i == 1) c.assertTrue(node.children().size() == 1
                    && report.nodes().get(node.children().get(0).node()).implementation().equals("minecraft:replace_single_block"),
                    "patch child resolves to native replacement");
        }
        String row = "I " + world.getRegistryKey().getValue() + " " + key.getValue() + " " + plan;
        System.out.println("UNBOUND_EXTENSION_INVENTORY " + phase() + " " + row);
        return row;
    }

    private static List<String> inspect(TestContext c, List<ServerWorld> worlds, boolean fresh) {
        checkInventories(c, worlds, fresh);
        WorldChunk[][] chunks = new WorldChunk[worlds.size()][2];
        var writes = new ArrayList<String>();
        for (int i = 0; i < worlds.size(); i++) {
            var world = worlds.get(i);
            var generator = (LogicalChunkGenerator)world.getChunkManager().getChunkGenerator();
            var key = i == 2 ? EXCLUDED : CAVERN;
            writes.add(inventory(c, world, generator, key));
            int shift = i == 1 ? FrameConstants.SECTOR_CHUNKS : 0;
            for (int j = 0; j < 2; j++) {
                int side = i == 1 ? 1 - j : j;
                var pos = new ChunkPos(31 + side - shift, 37 + shift);
                var probe = NativeGenerationProbe.begin(world, pos.x, pos.z);
                WorldChunk chunk;
                try { chunk = world.getChunk(pos.x, pos.z); }
                finally { NativeGenerationProbe.end(probe); }
                c.assertTrue((fresh && j == 0 ? probe.targetNoise.get() > 0 : fresh || probe.targetNoise.get() == 0)
                        && chunk.getStatus() == ChunkStatus.FULL && chunk.isLightOn(), "fresh generation or saved FULL " + pos);
                chunks[i][side] = chunk;
                var at = pos.getBlockPos(0, 64, 0);
                c.assertTrue(chunk.getBiomeForNoiseGen(at.getX() >> 2, 16, at.getZ() >> 2).matchesKey(key)
                        && world.getBiome(at).matchesKey(key)
                        && dev.kyoki.unbound.worldgen.LogicalBiomeQueries.stored(world, generator, generator.getBiomeSource(),
                                at.getX() >> 2, 16, at.getZ() >> 2, null).matchesKey(key),
                        "stored, jittered and direct extension biome must follow the source " + key);
            }
        }
        int patches = 0, ore = 0;
        boolean crossed = false;
        for (int side = 0; side < 2; side++) {
            var a = chunks[0][side];
            for (int s = 0; s < a.getSectionArray().length; s++) {
                var left = a.getSection(s);
                var right = chunks[1][side].getSection(s);
                var control = chunks[2][side].getSection(s);
                var foreign = chunks[3][side].getSection(s);
                for (int dy = 0; dy < 16; dy++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                    var block = left.getBlockState(x, dy, z);
                    var host = control.getBlockState(x, dy, z);
                    boolean edited = !fresh && side == 0 && x == 4 && z == 3 && a.getBottomY() + 16 * s + dy == 64;
                    c.assertTrue(edited ? foreign.getBlockState(x, dy, z).isOf(Blocks.DIAMOND_BLOCK)
                            : block == foreign.getBlockState(x, dy, z), "foreign terrain and isolated edit");
                    c.assertTrue(block == right.getBlockState(x, dy, z), "translation and opposite request order");
                    c.assertTrue(!block.isOf(Blocks.NETHER_GOLD_ORE) && !block.isOf(Blocks.GILDED_BLACKSTONE)
                            && !host.isOf(Blocks.NETHER_QUARTZ_ORE) && !host.isOf(Blocks.BLUE_CONCRETE)
                            && !host.isOf(Blocks.NETHER_GOLD_ORE), "unassigned, unmatched and excluded controls");
                    if (host == block) continue;
                    int y = a.getBottomY() + s * 16 + dy;
                    boolean patch = block.isOf(Blocks.BLUE_CONCRETE);
                    c.assertTrue((host.isOf(Blocks.DEEPSLATE) || host.isOf(Blocks.TUFF))
                            && (patch || block.isOf(Blocks.NETHER_QUARTZ_ORE))
                            && Math.floorMod(y - (patch ? 64 : 128), 384) == 0, "bounded placement on eligible rock");
                    if (patch) {
                        patches++;
                        // Only the east owner's x=0 origin can reach the west chunk's x=15.
                        if (side == 0 && x == 15 && chunks[0][1].getSection(s).getBlockState(0, dy, z).isOf(Blocks.BLUE_CONCRETE))
                            crossed = true;
                    } else ore++;
                    writes.add((patch ? "P " : "O ") + (16 * side + x) + " " + y + " " + z);
                }
            }
        }
        c.assertTrue(ore > 0 && patches > 0 && crossed, "both assignments generated with a continuous cross-edge patch");
        var world = worlds.get(3);
        var pos = chunks[3][0].getPos().getBlockPos(4, 64, 3);
        if (fresh) c.assertTrue(world.setBlockState(pos, Blocks.DIAMOND_BLOCK.getDefaultState()), "edit foreign world");
        c.assertTrue(world.getBlockState(pos).isOf(Blocks.DIAMOND_BLOCK)
                && !worlds.get(0).getBlockState(pos).isOf(Blocks.DIAMOND_BLOCK), "edit belongs only to the foreign key");
        System.out.println("UNBOUND_FOREIGN_DIMENSION: phase=" + phase() + " fresh=" + fresh + " owner=" + state(world).space().value());
        System.out.println("UNBOUND_REGISTERED_PATCH: phase=" + phase() + " fresh=" + fresh + " patches=" + patches + " ore=" + ore);
        return writes;
    }

    private static void checkInventories(TestContext c, List<ServerWorld> worlds, boolean fresh) {
        var reports = new ArrayList<ExtensionInventory>();
        var sources = new ArrayList<>(worlds);
        sources.add(GenerationGameTest.world(c, RegistryKey.of(RegistryKeys.WORLD, EMBERS)));
        sources.add(GenerationGameTest.world(c, RegistryKey.of(RegistryKeys.WORLD, BOARD)));
        for (var world : sources) {
            var generator = (LogicalChunkGenerator)world.getChunkManager().getChunkGenerator();
            reports.add(generator.extensionInventory().orElseThrow());
        }
        var embers = reports.get(reports.size() - 2);
        c.assertTrue(embers.biomes().equals(List.of("unbound_test:embers")) && embers.assignments().stream()
                .map(ExtensionInventory.Assignment::seedKey).toList().equals(List.of("unbound_test:soul_soil_host",
                        "minecraft:patch_fire", "unbound_test:blue_embers", "unbound_test:canopy_caps",
                        "unbound_test:cavern_caps")), "assigned soil, fire and foreign patches");
        var board = reports.get(reports.size() - 1);
        var selected = java.util.Set.of("minecraft:spring_open", "minecraft:spring_closed", "minecraft:spring_lava",
                "minecraft:glowstone", "minecraft:glowstone_extra", "minecraft:patch_fire", "minecraft:patch_soul_fire",
                "minecraft:patch_crimson_roots", "minecraft:crimson_forest_vegetation", "minecraft:basalt_pillar",
                "minecraft:weeping_vines", "minecraft:crimson_fungi",
                "minecraft:brown_mushroom_nether", "minecraft:red_mushroom_nether",
                "minecraft:brown_mushroom_normal", "minecraft:red_mushroom_normal",
                "minecraft:ore_ancient_debris_large", "minecraft:ore_debris_small",
                "minecraft:ore_blackstone", "minecraft:ore_gravel_nether", "minecraft:ore_gold_nether",
                "minecraft:ore_magma", "minecraft:ore_quartz_nether", "minecraft:ore_soul_sand");
        c.assertTrue(java.util.Set.copyOf(board.biomes()).equals(java.util.Set.of(
                "minecraft:nether_wastes", "minecraft:crimson_forest", "minecraft:soul_sand_valley"))
                && board.assignments().size() == 53 && board.assignments().stream()
                .filter(a -> a.recipe() != null).map(ExtensionInventory.Assignment::seedKey)
                .collect(java.util.stream.Collectors.toSet()).equals(selected), "checkerboard assignments and selected keys");
        for (var slot : board.assignments()) {
            var key = board.nodes().get(slot.node()).key();
            c.assertTrue(selected.contains(key) ? slot.recipe() != null && key.equals(slot.seedKey())
                    : slot.recipe() == null && slot.reason() != null, "checkerboard assignment decision " + key);
        }
        c.assertTrue(board.assignments().stream().filter(a -> "minecraft:patch_fire".equals(a.seedKey())).count() == 3
                && board.assignments().stream().filter(a -> "minecraft:patch_soul_fire".equals(a.seedKey())).count() == 2,
                "each fire stream is only selected for its assigned biomes");
        c.assertTrue(board.assignments().stream().filter(a -> a.seedKey() != null
                && a.seedKey().contains("_mushroom_")).count() == 6, "six assigned native mushroom streams");
        c.assertTrue(board.assignments().stream().filter(a -> a.recipe() != null).count() == 53, "53 native assignments");
        c.assertTrue(board.assignments().stream().filter(a -> "minecraft:crimson_fungi".equals(a.seedKey())).count() == 1,
                "only crimson forest receives huge fungi on this board");
        var path = c.getWorld().getServer().getSavePath(WorldSavePath.ROOT).resolve("extension-inventory.json");
        var json = new com.google.gson.GsonBuilder().serializeNulls().setPrettyPrinting().create().toJson(reports);
        try {
            if (fresh) Files.writeString(path, json, java.nio.file.StandardOpenOption.CREATE_NEW);
            else c.assertTrue(Files.readString(path).equals(json), "all six extension inventories after eviction or restart");
        } catch (IOException ex) { throw new UncheckedIOException(ex); }
    }
}
