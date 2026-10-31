package dev.kyoki.unbound.gametest;

import static dev.kyoki.unbound.gametest.RebaseHarness.*;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.frame.RebaseEngine;
import dev.kyoki.unbound.spatial.FrameConstants;
import dev.kyoki.unbound.spatial.GenerationAtlas;
import dev.kyoki.unbound.spatial.SimulationOrigin;
import dev.kyoki.unbound.worldgen.LogicalChunkGenerator;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;

/** P4.8: paired live FULL generation, with raw timings retained even when the performance gate fails. */
public class GenerationPerformanceGameTest implements FabricGameTest {
    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void genVanillaParityWrite(TestContext context) {
        if (skip(context, "genVanillaParityWrite", "perf-write")) return;
        VanillaParityBenchmark.run(context, false);
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void genVanillaParityReload(TestContext context) {
        if (skip(context, "genVanillaParityReload", "perf-reload")) return;
        VanillaParityBenchmark.run(context, true);
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void genPerformance(TestContext context) {
        if (skip(context, "genPerformance", "single")) return;
        ServerWorld near = GenerationGameTest.world(context, GenerationGameTest.key("testgenperfa"));
        ServerWorld far = GenerationGameTest.world(context, GenerationGameTest.key("testgenperfb"));
        BigInteger farSector = BigInteger.TEN.pow(12).divide(BigInteger.valueOf(GenerationAtlas.TILE_BLOCKS))
                .multiply(BigInteger.valueOf(GenerationAtlas.TILE_BLOCKS / FrameConstants.SECTOR_BLOCKS));
        FrameState target = new FrameState(new SimulationOrigin(state(far).space(), farSector, farSector), BigInteger.ZERO);
        CompletableFuture<RebaseEngine.Result>[] moved = new CompletableFuture[1];
        JsonArray pairs = new JsonArray();
        long[] started = {0};
        int[] completed = {0};
        run(context, List.of(
                once(() -> {
                    calm(near.getServer());
                    context.assertTrue(state(near).isZero() && state(far).isZero(), "performance aliases must start in fresh zero frames");
                    context.assertTrue(near.getSeed() == far.getSeed(), "performance worlds must have the same seed");
                    for (ServerWorld world : List.of(near, far)) {
                        context.assertTrue(world.getChunkManager().getChunkGenerator() instanceof LogicalChunkGenerator,
                                "benchmark must exercise the live logical generator");
                        var generator = (LogicalChunkGenerator)world.getChunkManager().getChunkGenerator();
                        context.assertTrue(generator.logicalDimension().toString().equals("unbound:overworld"), "benchmark aliases must share canonical terrain identity");
                    }
                    moved[0] = engine(far).requestUnoccupied(far, target);
                }),
                until(() -> moved[0].isDone()),
                once(() -> {
                    context.assertTrue(moved[0].join().ok(), "far performance frame selection failed: " + moved[0].join().message());
                    context.assertTrue(state(far).equals(target), "far performance frame was not selected exactly");
                    started[0] = System.currentTimeMillis();
                    dev.kyoki.unbound.Unbound.LOGGER.info("P4.8 benchmark JVM PID {}: 16 warm pairs, then 200 measured FULL pairs", ProcessHandle.current().pid());
                }),
                () -> {
                    if (completed[0] == 216) return true;
                    int sample = completed[0], x = 256 + sample % 16 * 4, z = 256 + sample / 16 * 4;
                    boolean nearFirst = (sample & 1) == 0;
                    long nearNanos, farNanos;
                    if (nearFirst) { nearNanos = full(context, near, x, z); farNanos = full(context, far, x, z); }
                    else { farNanos = full(context, far, x, z); nearNanos = full(context, near, x, z); }
                    if (sample >= 16) {
                        JsonObject pair = new JsonObject();
                        pair.addProperty("index", sample - 16);
                        pair.addProperty("chunk_x", x); pair.addProperty("chunk_z", z);
                        pair.addProperty("first", nearFirst ? "near" : "far");
                        pair.addProperty("near_ns", nearNanos); pair.addProperty("far_ns", farNanos);
                        pairs.add(pair);
                    }
                    completed[0]++;
                    if (completed[0] == 16 || completed[0] % 16 == 0)
                        dev.kyoki.unbound.Unbound.LOGGER.info("P4.8 FULL pairs: {} warm, {} / 200 measured", Math.min(16, completed[0]), pairs.size());
                    return false; // Retire working-set tickets between pairs instead of retaining the entire sample in one tick.
                },
                () -> {
                    JsonObject result = new JsonObject();
                    result.addProperty("format", 1); result.addProperty("pipeline", "FULL");
                    result.addProperty("pid", ProcessHandle.current().pid());
                    result.addProperty("started_epoch_ms", started[0]); result.addProperty("finished_epoch_ms", System.currentTimeMillis());
                    result.addProperty("warmup_pairs", 16);
                    result.addProperty("logical_dimension", "unbound:overworld");
                    result.addProperty("near_dimension", near.getRegistryKey().getValue().toString());
                    result.addProperty("far_dimension", far.getRegistryKey().getValue().toString());
                    result.addProperty("near_seed", near.getSeed()); result.addProperty("far_seed", far.getSeed());
                    result.add("near_frame", frame(state(near))); result.add("far_frame", frame(state(far)));
                    result.add("pairs", pairs);
                    Path output = Path.of("gen-performance.json").toAbsolutePath();
                    Path temporary = output.resolveSibling("gen-performance.json.tmp");
                    Files.writeString(temporary, new GsonBuilder().setPrettyPrinting().create().toJson(result), StandardCharsets.UTF_8);
                    Files.move(temporary, output, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                    dev.kyoki.unbound.Unbound.LOGGER.info("P4.8 raw benchmark written: {}", output);
                    return true; // gen_perf.py derives the verdict from the raw medians once, without resampling.
                }));
    }

    private static long full(TestContext context, ServerWorld world, int x, int z) {
        context.assertTrue(world.getChunkManager().getWorldChunk(x, z) == null, "performance target was already FULL: " + world.getRegistryKey().getValue() + " " + x + "," + z);
        long start = System.nanoTime();
        world.getChunk(x, z); // Real synchronous ServerChunkManager pipeline through features, light and FULL.
        return System.nanoTime() - start;
    }

    private static JsonObject frame(FrameState frame) {
        JsonObject result = new JsonObject();
        result.addProperty("sector_x", frame.origin().sectorX().toBigIntegerExact().toString());
        result.addProperty("sector_z", frame.origin().sectorZ().toBigIntegerExact().toString());
        result.addProperty("y_sector", frame.ySector().toBigIntegerExact().toString());
        return result;
    }
}
