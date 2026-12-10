package dev.kyoki.unbound.gametest;

import static dev.kyoki.unbound.gametest.RebaseHarness.*;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.sun.management.OperatingSystemMXBean;
import dev.kyoki.unbound.perf.NativeGenerationProbe;
import dev.kyoki.unbound.perf.ParityRuntimeControl;
import dev.kyoki.unbound.worldgen.GenerationContext;
import dev.kyoki.unbound.worldgen.LogicalChunkGenerator;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.test.TestContext;
import net.minecraft.util.Identifier;
import net.minecraft.world.World;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.gen.chunk.NoiseChunkGenerator;

/** Server half of P5.8; the existing review client supplies the separate actual-visible measurements. */
final class VanillaParityBenchmark {
    private static final String[] PROFILES = {"normal", "amplified", "nether", "end"};
    private static final int[][] SETTINGS = {{8, 5}, {12, 12}};
    private static final boolean GENERATION_RESOURCES = Boolean.getBoolean("unbound.perf.generationResources");
    private VanillaParityBenchmark() { }

    static void run(TestContext context, boolean reload) {
        int samples = Integer.getInteger("unbound.perf.samples", 200);
        int warmups = Integer.getInteger("unbound.perf.warmups", 16);
        int sampleStart = Integer.getInteger("unbound.perf.sampleStart", 0);
        context.assertTrue(samples > 0 && warmups >= 0 && sampleStart >= 0, "benchmark sample counts/offset are explicit and valid");
        Math.addExact(sampleStart, Math.addExact(samples, warmups));
        String selectedProfile = System.getProperty("unbound.perf.profile", "");
        String selectedMode = System.getProperty("unbound.perf.modeFilter", "");
        String reloadSourceMode = System.getProperty("unbound.perf.reloadSourceMode", "cold");
        int selectedView = Integer.getInteger("unbound.perf.view", 0);
        context.assertTrue(selectedProfile.isEmpty() || List.of(PROFILES).contains(selectedProfile), "diagnostic profile must exist");
        context.assertTrue(selectedMode.isEmpty() || List.of(reload ? new String[]{"reload"} : new String[]{"cold", "contiguous"}).contains(selectedMode), "diagnostic mode must exist in this lifetime");
        context.assertTrue(!reload || List.of("cold", "contiguous").contains(reloadSourceMode), "saved reload must name its writer coordinate mode");
        context.assertTrue(selectedView == 0 || selectedView == 8 || selectedView == 12, "diagnostic settings must exist");
        var server = context.getWorld().getServer();
        JsonObject result = new JsonObject();
        JsonArray groups = new JsonArray();
        result.addProperty("format", 2);
        result.addProperty("suite", "vanilla-parity");
        result.addProperty("lifetime", reload ? "reload" : "write");
        result.addProperty("complete", false);
        result.addProperty("pid", ProcessHandle.current().pid());
        result.addProperty("started_epoch_ms", System.currentTimeMillis());
        result.addProperty("heap_max_bytes", Runtime.getRuntime().maxMemory());
        result.addProperty("java_version", System.getProperty("java.version"));
        result.addProperty("processors", Runtime.getRuntime().availableProcessors());
        result.addProperty("jvm_arguments", ManagementFactory.getRuntimeMXBean().getInputArguments().toString());
        result.addProperty("samples", samples); result.addProperty("warmup_pairs", warmups);
        result.addProperty("sample_start", sampleStart);
        result.addProperty("diagnostic_profile", selectedProfile);
        result.addProperty("diagnostic_mode", selectedMode);
        if (reload) result.addProperty("reload_source_mode", reloadSourceMode);
        result.addProperty("diagnostic_view", selectedView);
        result.addProperty("pipeline", "FULL target chunk including all native dependency work");
        result.addProperty("server_workload", "200 matched target chunks per mode; native dependencies stay inside each timer; actual client watched-halo/render work is measured separately");
        result.addProperty("reload_fixture", "identical nonzero inhabited time forces both sides to retain saved FULL simulation state");
        result.addProperty("throughput_definition", "completed target chunks per sum of serial FULL request durations; combined alternating-pair batch wall time retained separately");
        result.add("groups", groups);
        Path output = Path.of(System.getProperty("unbound.perf.output", "gen-vanilla-parity-" + (reload ? "reload" : "write") + ".json")).toAbsolutePath();
        var control = ParityRuntimeControl.create("server", output);
        result.add("runtime_control", control.describe());
        int[] previous = new int[2];
        List<Step> steps = new ArrayList<>();
        steps.add(once(() -> {
            var rules = server.getGameRules();
            rules.get(net.minecraft.world.GameRules.RANDOM_TICK_SPEED).set(0, server);
            rules.get(net.minecraft.world.GameRules.DO_MOB_SPAWNING).set(false, server);
            rules.get(net.minecraft.world.GameRules.DO_FIRE_TICK).set(false, server);
            rules.get(net.minecraft.world.GameRules.DO_WEATHER_CYCLE).set(false, server);
            rules.get(net.minecraft.world.GameRules.DO_DAYLIGHT_CYCLE).set(false, server);
            previous[0] = server.getPlayerManager().getViewDistance();
            previous[1] = server.getPlayerManager().getSimulationDistance();
        }));
        for (int setting = 0; setting < SETTINGS.length; setting++) {
            int view = SETTINGS[setting][0], simulation = SETTINGS[setting][1], settingIndex = setting;
            if (selectedView != 0 && selectedView != view) continue;
            for (String profile : PROFILES) {
                if (!selectedProfile.isEmpty() && !selectedProfile.equals(profile)) continue;
                ServerWorld unbound = control.single() && control.side().equals("vanilla") ? null : world(context, "unbound", "perf_" + profile);
                ServerWorld vanilla = control.single() && control.side().equals("unbound") ? null : world(context, "unbound_vanilla_perf", profile);
                List<ServerWorld> worlds = unbound == null ? List.of(vanilla) : vanilla == null ? List.of(unbound) : List.of(unbound, vanilla);
                for (String mode : reload ? new String[]{"reload"} : new String[]{"cold", "contiguous"}) {
                    if (!selectedMode.isEmpty() && !selectedMode.equals(mode)) continue;
                    JsonObject group = new JsonObject();
                    JsonArray pairs = new JsonArray(), warmPairs = new JsonArray();
                    int[] completed = {0};
                    long[] drainStarted = {0};
                    long[] batchStarted = {0};
                    steps.add(once(() -> {
                        server.getPlayerManager().setViewDistance(view);
                        server.getPlayerManager().setSimulationDistance(simulation);
                        if (unbound != null) validateWorld(context, profile, unbound, true);
                        if (vanilla != null) validateWorld(context, profile, vanilla, false);
                        if (unbound != null && vanilla != null) context.assertTrue(unbound.getSeed() == vanilla.getSeed(), "native seeds match");
                        group.addProperty("profile", profile); group.addProperty("mode", mode);
                        group.addProperty("view_distance", view); group.addProperty("simulation_distance", simulation);
                        if (unbound != null) group.add("unbound", describe(unbound));
                        if (vanilla != null) group.add("vanilla", describe(vanilla));
                        group.add("warmup_pairs", warmPairs); group.add("pairs", pairs);
                        groups.add(group);
                        checkpoint(output, result);
                    }));
                    steps.add(() -> {
                        int ordinal = completed[0], sample = sampleStart + ordinal, index = ordinal - warmups;
                        if (ordinal == warmups + samples) return true;
                        if (!control.acquire(profile, mode, view, simulation, sample)) return false;
                        if (ordinal == warmups) batchStarted[0] = System.nanoTime();
                        int[] coordinate = coordinate(reload ? reloadSourceMode : mode, settingIndex, sample);
                        boolean vanillaFirst = (sample & 1) == 0;
                        JsonObject pair = new JsonObject();
                        pair.addProperty("index", index);
                        pair.addProperty("chunk_x", coordinate[0]); pair.addProperty("chunk_z", coordinate[1]);
                        pair.addProperty("first", vanillaFirst ? "vanilla" : "unbound");
                        if (vanilla != null) pair.add("vanilla", new JsonObject());
                        if (unbound != null) pair.add("unbound", new JsonObject());
                        (index < 0 ? warmPairs : pairs).add(pair);
                        checkpoint(output, result);
                        if (control.single()) {
                            full(context, worlds.get(0), coordinate, mode, pair.getAsJsonObject(control.side()));
                        } else if (vanillaFirst) {
                            full(context, vanilla, coordinate, mode, pair.getAsJsonObject("vanilla"));
                            checkpoint(output, result);
                            full(context, unbound, coordinate, mode, pair.getAsJsonObject("unbound"));
                        } else {
                            full(context, unbound, coordinate, mode, pair.getAsJsonObject("unbound"));
                            checkpoint(output, result);
                            full(context, vanilla, coordinate, mode, pair.getAsJsonObject("vanilla"));
                        }
                        if (ordinal == warmups + samples - 1)
                            group.addProperty("measured_pair_batch_elapsed_ns", System.nanoTime() - batchStarted[0]);
                        if (!reload) for (ServerWorld world : worlds) {
                            var chunk = world.getChunk(coordinate[0], coordinate[1]);
                            chunk.setInhabitedTime(Math.max(1, chunk.getInhabitedTime()));
                            chunk.setNeedsSaving(true);
                        }
                        completed[0]++;
                        checkpoint(output, result);
                        control.completed(profile, mode, view, simulation, sample);
                        if (completed[0] % 16 == 0)
                            org.slf4j.LoggerFactory.getLogger("unbound-parity").info("P5.8 {} {}/{} {}: {} measured pairs", profile, view, simulation, mode, pairs.size());
                        return false;
                    });
                    steps.add(once(() -> {
                        worlds.forEach(world -> world.save(null, true, false));
                        drainStarted[0] = context.getTick();
                    }));
                    steps.add(() -> {
                        boolean empty = true;
                        for (ServerWorld world : worlds) {
                            empty &= world.getChunkManager().getLoadedChunkCount() == 0
                                    && !world.getChunkManager().threadedAnvilChunkStorage.shouldDelayShutdown();
                        }
                        context.assertTrue(empty || context.getTick() - drainStarted[0] <= 1200,
                                "native benchmark worlds must retire real tickets/chunks between groups");
                        return empty;
                    });
                }
            }
        }
        steps.add(once(() -> {
            server.getPlayerManager().setViewDistance(previous[0]);
            server.getPlayerManager().setSimulationDistance(previous[1]);
            result.addProperty("complete", true);
            checkpoint(output, result);
        }));
        RebaseHarness.run(context, steps.stream().<Step>map(step -> () -> {
            try { return step.run(); }
            catch (Exception | Error failure) {
                result.addProperty("failure", failure.toString());
                checkpoint(output, result);
                server.getPlayerManager().setViewDistance(previous[0]);
                server.getPlayerManager().setSimulationDistance(previous[1]);
                throw failure;
            }
        }).toList());
    }

    private static void full(TestContext context, ServerWorld world, int[] coordinate, String mode, JsonObject measured) {
        int x = coordinate[0], z = coordinate[1];
        if (!mode.equals("contiguous")) context.assertTrue(world.getChunkManager().getWorldChunk(x, z) == null,
                "cold/reload target must not already be a resident FULL chunk");
        if (!Boolean.getBoolean("unbound.perf.nativeControl"))
            context.assertTrue(GenerationContext.current() == null, "benchmark enters the genuine native request without a foreign generation context");
        var probe = NativeGenerationProbe.begin(world, x, z);
        long start = 0;
        net.minecraft.world.chunk.WorldChunk chunk;
        long duration;
        JsonObject resources = null;
        try {
            var baseline = GENERATION_RESOURCES && !mode.equals("reload") ? GenerationResources.begin() : null;
            start = System.nanoTime();
            chunk = world.getChunk(x, z);
            duration = System.nanoTime() - start;
            if (baseline != null) resources = GenerationResources.end(baseline);
        }
        catch (RuntimeException | Error failure) {
            if (start != 0) measured.addProperty("elapsed_until_failure_ns", System.nanoTime() - start);
            measured.addProperty("failure", failure.toString());
            probe.result().entrySet().forEach(entry -> measured.add(entry.getKey(), entry.getValue()));
            throw failure;
        }
        finally { NativeGenerationProbe.end(probe); }
        probe.result().entrySet().forEach(entry -> measured.add(entry.getKey(), entry.getValue()));
        measured.addProperty("ns", duration);
        if (resources != null) measured.add("resources", resources);
        measured.addProperty("required_columns", 1);
        measured.addProperty("completed_columns", 1);
        measured.addProperty("loaded_chunks_after", world.getChunkManager().getLoadedChunkCount());
        measured.addProperty("view_distance", world.getServer().getPlayerManager().getViewDistance());
        measured.addProperty("simulation_distance", world.getServer().getPlayerManager().getSimulationDistance());
        context.assertTrue(chunk.getStatus() == ChunkStatus.FULL, "timed native request returns FULL after all of its native dependency work");
        if (mode.equals("cold")) context.assertTrue(probe.targetNoise.get() > 0, "cold target really executes native generation");
        if (mode.equals("reload")) {
            context.assertTrue(probe.stages.isEmpty(), "saved reload must not execute any generation stage: " + measured);
            context.assertTrue(chunk.getInhabitedTime() >= 1, "saved FULL simulation state survives the actual JVM restart");
        }
    }

    /** The same native FULL interval on both JVMs, before any result/checkpoint serialization. */
    private static final class GenerationResources {
        private static final Path PROC_IO = Path.of("/proc/self/io");
        private static final Path PROC_STATUS = Path.of("/proc/self/status");
        private static final java.lang.management.OperatingSystemMXBean PLATFORM = ManagementFactory.getOperatingSystemMXBean();

        private record Baseline(long cpuNs, long ioBytes) { }

        static Baseline begin() {
            long bytes = diskBytes();
            return new Baseline(cpuTime(), bytes);
        }

        static JsonObject end(Baseline before) {
            long cpuNs = cpuTime() - before.cpuNs();
            long ioBytes = diskBytes() - before.ioBytes();
            long rssBytes = Math.multiplyExact(counter(read(PROC_STATUS), "VmRSS", "kB"), 1024);
            if (cpuNs < 0 || ioBytes < 0 || rssBytes <= 0)
                throw new IllegalStateException("Invalid Linux process resources around the native FULL request");
            var result = new JsonObject();
            result.addProperty("cpu_ns", cpuNs);
            result.addProperty("rss_bytes", rssBytes);
            result.addProperty("io_bytes", ioBytes);
            return result;
        }

        private static long cpuTime() {
            if (PLATFORM instanceof OperatingSystemMXBean system) {
                long value = system.getProcessCpuTime();
                if (value >= 0) return value;
            }
            throw new IllegalStateException("This JVM does not expose process CPU time for P5.8");
        }

        private static long diskBytes() {
            var lines = read(PROC_IO);
            return Math.addExact(counter(lines, "read_bytes", ""), counter(lines, "write_bytes", ""));
        }

        private static List<String> read(Path file) {
            try {
                return Files.readAllLines(file);
            } catch (IOException failure) {
                throw new IllegalStateException("Missing required Linux resource counters: " + file, failure);
            }
        }

        private static long counter(List<String> lines, String key, String unit) {
            String prefix = key + ':';
            for (String line : lines) {
                if (!line.startsWith(prefix)) continue;
                var parts = line.substring(prefix.length()).trim().split("\\s+");
                if (unit.isEmpty() ? parts.length != 1 : parts.length != 2 || !parts[1].equals(unit)) break;
                try {
                    long value = Long.parseLong(parts[0]);
                    if (value >= 0) return value;
                } catch (NumberFormatException invalid) {
                    break;
                }
            }
            throw new IllegalStateException("Missing or invalid Linux process counter: " + key);
        }
    }

    static int[] coordinate(String mode, int setting, int sample) {
        if (mode.equals("contiguous")) {
            int row = sample / 20, column = sample % 20;
            return new int[]{16000 + setting * 4096 + (row % 2 == 0 ? column : 19 - column), 16000 + row};
        }
        return new int[]{4096 + setting * 4096 + sample % 16 * 128, 4096 + sample / 16 * 128};
    }

    private static ServerWorld world(TestContext context, String namespace, String path) {
        RegistryKey<World> key = RegistryKey.of(RegistryKeys.WORLD, new Identifier(namespace, path));
        ServerWorld world = context.getWorld().getServer().getWorld(key);
        context.assertTrue(world != null, "shared benchmark datapack dimension exists: " + key.getValue());
        return world;
    }

    private static void validateWorld(TestContext context, String profile, ServerWorld world, boolean logicalSide) {
        String expected = profile.equals("normal") ? "minecraft:overworld" : "minecraft:" + profile;
        if (logicalSide) {
            context.assertTrue(world.getChunkManager().getChunkGenerator() instanceof LogicalChunkGenerator,
                    "UNBOUND side uses the production logical generator");
            context.assertTrue(world.getBottomY() == -768 && world.getHeight() == 1536,
                    "parity must use the approved production 1536-block window [-768,768)");
            context.assertTrue(state(world).isZero(), "server benchmark starts in an exact zero logical frame");
            var logical = (LogicalChunkGenerator)world.getChunkManager().getChunkGenerator();
            context.assertTrue(logical.pagedSections(), "parity exercises canonical section ownership");
            context.assertTrue(logical.settings().getKey().orElseThrow().getValue().toString().equals(expected), "logical generator settings match");
        } else {
            context.assertTrue(world.getChunkManager().getChunkGenerator().getClass() == NoiseChunkGenerator.class
                    && !world.getRegistryKey().getValue().getNamespace().equals("unbound"), "native control keeps native generator/storage");
            var nativeGenerator = (NoiseChunkGenerator)world.getChunkManager().getChunkGenerator();
            context.assertTrue(nativeGenerator.getSettings().getKey().orElseThrow().getValue().toString().equals(expected), "native generator settings match");
        }
    }

    private static JsonObject describe(ServerWorld world) {
        JsonObject result = new JsonObject();
        result.addProperty("dimension", world.getRegistryKey().getValue().toString());
        result.addProperty("seed", world.getSeed());
        result.addProperty("generator_class", world.getChunkManager().getChunkGenerator().getClass().getName());
        result.addProperty("min_y", world.getBottomY()); result.addProperty("height", world.getHeight());
        return result;
    }

    private static void checkpoint(Path output, JsonObject result) {
        try {
            result.addProperty("finished_epoch_ms", System.currentTimeMillis());
            Files.createDirectories(output.getParent());
            Path temporary = output.resolveSibling(output.getFileName() + ".tmp");
            Files.writeString(temporary, new GsonBuilder().setPrettyPrinting().create().toJson(result));
            Files.move(temporary, output, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (java.io.IOException failure) { throw new java.io.UncheckedIOException(failure); }
    }
}
