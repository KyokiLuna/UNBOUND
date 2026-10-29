package dev.kyoki.unbound.gametest;

import static dev.kyoki.unbound.gametest.RebaseHarness.*;

import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.frame.PhysicalCache;
import dev.kyoki.unbound.frame.RebaseEngine;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Blocks;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.LightType;

/** Real save routing: a pristine VOID target has no saved record, edits persist across JVMs, and reverting deletes that record. */
public class PristineVoidGameTest implements FabricGameTest {
    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void pristineVoidElisionKeepsEdits(TestContext context) {
        if (skip(context, "pristineVoidElisionKeepsEdits", "single", "write", "verify")) return;
        ServerWorld world = GenerationGameTest.world(context, GenerationGameTest.key("testgenelision"));
        FrameState[] selected = new FrameState[1];
        CompletableFuture<RebaseEngine.Result>[] result = new CompletableFuture[1];
        BlockPos edit = new BlockPos(25 * 16 + 8, 100, 25 * 16 + 8);
        Path dimension = RebaseEngine.dimensionDir(world.getServer(), world.getRegistryKey());
        Path marker = dimension.resolve("unbound-pristine-writer.txt");
        List<Step> steps = new ArrayList<>();
        steps.add(once(() -> {
            calm(world.getServer());
            selected[0] = new FrameState(state(world).origin(), BigInteger.valueOf(488));
            if (phase().equals("verify")) {
                context.assertTrue(state(world).equals(selected[0]), "void frame survived the JVM restart");
                try {
                    context.assertTrue(Long.parseLong(Files.readString(marker).strip()) != ProcessHandle.current().pid(), "edit verification requires another JVM");
                } catch (IOException e) { throw new UncheckedIOException(e); }
            }
            result[0] = engine(world).requestUnoccupied(world, selected[0]);
        }));
        steps.add(until(() -> result[0].isDone()));
        steps.add(once(() -> {
            context.assertTrue(result[0].join().ok(), "select pristine void window: " + result[0].join().message());
            var chunk = world.getChunk(edit.getX() >> 4, edit.getZ() >> 4);
            if (phase().equals("verify")) {
                context.assertTrue(world.getBlockState(edit).isOf(Blocks.DIAMOND_BLOCK), "edited void block survived another JVM");
                assertEditedRecord(context, world, edit);
                world.setBlockState(edit, Blocks.AIR.getDefaultState());
            } else {
                for (var section : chunk.getSectionArray()) context.assertTrue(section.isEmpty(), "fresh void chunk contains a block");
                save(world, edit);
                assertNoRecord(context, world, edit, "fresh pristine VOID target");
                world.setBlockState(edit, Blocks.DIAMOND_BLOCK.getDefaultState());
                save(world, edit);
                assertEditedRecord(context, world, edit);
                try { Files.writeString(marker, Long.toString(ProcessHandle.current().pid())); }
                catch (IOException e) { throw new UncheckedIOException(e); }
            }
        }));
        if (phase().equals("verify")) {
            int[] lightTicks = {0};
            steps.add(() -> {
                if (++lightTicks[0] > 200) throw new IllegalStateException("void skylight did not recover after removing the edited block");
                return lightTicks[0] >= 20 && world.getLightLevel(LightType.SKY, edit) == 15
                        && world.getLightLevel(LightType.SKY, new BlockPos(edit.getX(), world.getBottomY() + 1, edit.getZ())) == 15;
            });
            steps.add(once(() -> {
                save(world, edit);
                assertNoRecord(context, world, edit, "reverted pristine VOID target");
            }));
        }
        steps.add(once(() -> dev.kyoki.unbound.Unbound.LOGGER.info(
                "P4.7 target {} saved-record checks complete; aggregate .ubr bytes including conservative neighboring records: {}",
                new ChunkPos(edit), bytes(dimension.resolve("unbound-pager")))));
        // Retire all tall chunks through the real rebase drain, leaving the accepted frame selected for restart verification.
        steps.add(once(() -> result[0] = engine(world).requestUnoccupied(world, selected[0].moved(BigInteger.ZERO, BigInteger.ZERO, BigInteger.ONE))));
        steps.add(until(() -> result[0].isDone()));
        steps.add(once(() -> {
            context.assertTrue(result[0].join().ok(), "drain void working set: " + result[0].join().message());
            result[0] = engine(world).requestUnoccupied(world, selected[0]);
        }));
        steps.add(until(() -> result[0].isDone()));
        steps.add(once(() -> context.assertTrue(result[0].join().ok(), "restore accepted void frame: " + result[0].join().message())));
        run(context, steps);
    }

    private static void save(ServerWorld world, BlockPos pos) {
        world.getChunk(pos.getX() >> 4, pos.getZ() >> 4).setNeedsSaving(true);
        world.save(null, true, false);
        ((PhysicalCache) world).unbound$flushPhysical();
        world.getChunkManager().threadedAnvilChunkStorage.completeAll();
    }

    private static void assertNoRecord(TestContext context, ServerWorld world, BlockPos pos, String state) {
        var stored = world.getChunkManager().threadedAnvilChunkStorage.getNbt(new ChunkPos(pos)).join();
        context.assertTrue(stored.isEmpty(), state + " retained a saved chunk record");
    }

    private static void assertEditedRecord(TestContext context, ServerWorld world, BlockPos pos) {
        var stored = world.getChunkManager().threadedAnvilChunkStorage.getNbt(new ChunkPos(pos)).join();
        context.assertTrue(stored.isPresent(), "edited VOID target has no saved chunk record");
        boolean diamond = false;
        for (NbtElement entry : stored.orElseThrow().getList("sections", NbtElement.COMPOUND_TYPE)) {
            NbtCompound section = (NbtCompound) entry;
            for (NbtElement palette : section.getCompound("block_states").getList("palette", NbtElement.COMPOUND_TYPE)) {
                if (((NbtCompound) palette).getString("Name").equals("minecraft:diamond_block")) diamond = true;
            }
        }
        context.assertTrue(diamond, "saved VOID target record does not contain the edited diamond block");
    }

    /** Count UNBOUND region-log bytes only; frame journals, locks and test markers are metadata, not chunk payloads. */
    private static long bytes(Path root) {
        if (!Files.exists(root)) return 0;
        try (var files = Files.walk(root)) {
            long total = 0;
            for (Path file : files.filter(p -> p.toString().endsWith(".ubr")).toList()) total += Files.size(file);
            return total;
        } catch (IOException e) { throw new UncheckedIOException(e); }
    }
}
