package dev.kyoki.unbound.gametest;

import static dev.kyoki.unbound.gametest.RebaseHarness.*;

import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.frame.RebaseEngine;
import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.WorldSavePath;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.LightType;

/** P4.7: actual tall FULL chunks at logical Y=+/-10^6, with saved frames and light across two JVMs. */
public class GenerationVerticalGameTest implements FabricGameTest {
    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void verticalStrataDefaultVoid(TestContext c) {
        if (skip(c, "verticalStrataDefaultVoid", "single", "write", "verify")) return;
        List<Step> steps = new ArrayList<>();
        for (int sign : new int[]{-1, 1}) {
            ServerWorld world = GenerationGameTest.world(c, GenerationGameTest.key(sign < 0 ? "testgenvminus" : "testgenvplus"));
            FrameState target = new FrameState(state(world).origin(), BigInteger.valueOf(488L * sign));
            Path marker = world.getServer().getSavePath(WorldSavePath.ROOT).normalize().resolve("unbound-void-" + sign + ".txt");
            CompletableFuture<RebaseEngine.Result>[] move = new CompletableFuture[1];
            steps.add(once(() -> {
                calm(world.getServer());
                if (phase().equals("verify")) {
                    c.assertTrue(state(world).equals(target), "nonzero vertical frame survived a real JVM restart");
                    try {
                        long writer = Long.parseLong(Files.readString(marker).strip());
                        c.assertTrue(writer != ProcessHandle.current().pid(), "void verification needs another JVM");
                    } catch (java.io.IOException e) { throw new java.io.UncheckedIOException(e); }
                }
                move[0] = engine(world).requestUnoccupied(world, target);
            }));
            steps.add(until(() -> move[0].isDone()));
            steps.add(once(() -> {
                c.assertTrue(move[0].join().ok(), "void window selection: " + move[0].join().message());
                var chunk = world.getChunk(9, 9);
                c.assertTrue(chunk.isLightOn(), "FULL void chunk has completed lighting");
                for (var section : chunk.getSectionArray()) c.assertTrue(section.isEmpty(), "void slab contains terrain");
                for (int y : new int[]{world.getBottomY() + 1, 576 * sign, world.getTopY() - 1}) {
                    BlockPos pos = new BlockPos(9 * 16 + 8, y, 9 * 16 + 8);
                    c.assertTrue(world.getLightLevel(LightType.SKY, pos) == 15, "empty stratum has full skylight at " + y);
                    c.assertTrue(world.getLightLevel(LightType.BLOCK, pos) == 0, "empty stratum has zero block light at " + y);
                }
                c.assertTrue(world.getTime() >= 0, "real server world is active");
                world.save(null, true, false);
                try { Files.writeString(marker, Long.toString(ProcessHandle.current().pid())); }
                catch (java.io.IOException e) { throw new java.io.UncheckedIOException(e); }
            }));
        }
        run(c, steps);
    }
}
