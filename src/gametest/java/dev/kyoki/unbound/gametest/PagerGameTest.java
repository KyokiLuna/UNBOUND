package dev.kyoki.unbound.gametest;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.registry.Registries;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.Identifier;
import net.minecraft.util.WorldSavePath;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.World;
import net.minecraft.world.dimension.DimensionType;

/**
 * P2.6: an UNBOUND dimension's chunk IO goes through the pager (no vanilla .mca), edits at the far edge of the
 * physical window persist, and they survive a real restart.
 *
 * restartKeepsEdits spans two server lifetimes. scripts/run_gametest.py runs the suite twice against the same world:
 * -PunboundPhase=write (makes and saves the edits) then -PunboundPhase=verify (a new JVM must find them). In any
 * other mode the test fails on purpose, because a single lifetime cannot prove anything about restarts.
 */
public class PagerGameTest implements FabricGameTest {
    static final RegistryKey<World> UNBOUND = RegistryKey.of(RegistryKeys.WORLD, new Identifier("unbound", "overworld"));
    private static final String MARKER = "unbound-restart-marker.txt";

    private record Edit(BlockPos pos, Block block) { }

    private static final List<Edit> EDITS = List.of(
            new Edit(new BlockPos(0, 70, 0), Blocks.DIAMOND_BLOCK),
            new Edit(new BlockPos(29_999_893, 70, -29_999_899), Blocks.GOLD_BLOCK),          // far +x / -z edge of the physical window
            new Edit(new BlockPos(-29_999_900, 80, 29_999_900), Blocks.EMERALD_BLOCK),       // far -x / +z edge
            new Edit(new BlockPos(123_456, 90, -654_321), Blocks.LAPIS_BLOCK));              // ordinary far-away chunk

    private static ServerWorld unbound(TestContext context) {
        ServerWorld world = context.getWorld().getServer().getWorld(UNBOUND);
        context.assertTrue(world != null, "dimension unbound:overworld must exist (datapack not loaded?)");
        return world;
    }

    private static Path dimensionDir(MinecraftServer server) {
        return DimensionType.getSaveDirectory(UNBOUND, server.getSavePath(WorldSavePath.ROOT).normalize());
    }

    private static long count(Path dir, String suffix) throws IOException {
        if (!Files.isDirectory(dir)) return 0;
        try (Stream<Path> s = Files.walk(dir)) { return s.filter(p -> p.toString().endsWith(suffix)).count(); }
    }

    private static void place(ServerWorld world, Edit edit) {
        world.getChunk(new ChunkPos(edit.pos()).x, new ChunkPos(edit.pos()).z); // load (generates or reads) the chunk
        world.setBlockState(edit.pos(), edit.block().getDefaultState());
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 1200)
    public void edgeAtFarKeyPersists(TestContext context) throws IOException {
        if (RebaseHarness.skip(context, "edgeAtFarKeyPersists", "single", "write", "verify")) return;
        ServerWorld world = unbound(context);
        MinecraftServer server = world.getServer();
        Edit edit = EDITS.get(1);
        ChunkPos chunk = new ChunkPos(edit.pos());
        context.assertTrue(chunk.x == 1_874_993 && chunk.z == -1_874_994, "test key is the intended edge chunk, got " + chunk);

        place(world, edit);
        context.assertTrue(world.getBlockState(edit.pos()).isOf(edit.block()), "edit is visible in the loaded chunk");
        world.getChunkManager().save(true);

        var stored = world.getChunkManager().threadedAnvilChunkStorage.getNbt(chunk).join();
        context.assertTrue(stored.isPresent(), "chunk NBT must be readable back through the storage worker");
        context.assertTrue(stored.get().getInt("xPos") == chunk.x && stored.get().getInt("zPos") == chunk.z, "stored NBT keeps the chunk's own coordinates");
        context.assertTrue(stored.get().toString().contains(Registries.BLOCK.getId(edit.block()).toString()), "stored NBT contains the edited block");

        Path dim = dimensionDir(server);
        context.assertTrue(count(dim.resolve("unbound-pager"), ".ubr") >= 1, "pager wrote at least one region log under " + dim.resolve("unbound-pager"));
        context.assertTrue(count(dim.resolve("region"), ".mca") == 0, "no vanilla .mca files may exist for an UNBOUND dimension");
        context.complete();
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2400)
    public void restartKeepsEdits(TestContext context) throws IOException {
        if (RebaseHarness.skip(context, "restartKeepsEdits", "write", "verify")) return;
        ServerWorld world = unbound(context);
        Path marker = world.getServer().getSavePath(WorldSavePath.ROOT).normalize().resolve(MARKER);
        String phase = System.getProperty("unbound.test.phase", "single");
        switch (phase) {
            case "write" -> {
                List<String> lines = new ArrayList<>();
                lines.add("pid " + ProcessHandle.current().pid());
                for (Edit e : EDITS) {
                    place(world, e);
                    lines.add(e.pos().getX() + " " + e.pos().getY() + " " + e.pos().getZ() + " " + Registries.BLOCK.getId(e.block()));
                }
                world.getChunkManager().save(true);
                world.getServer().save(false, true, true);
                Files.write(marker, lines);
                context.complete();
            }
            case "verify" -> {
                context.assertTrue(Files.exists(marker), "no write phase ran against this world (missing " + marker + ")");
                List<String> lines = Files.readAllLines(marker);
                long writer = Long.parseLong(lines.get(0).split(" ")[1]);
                context.assertTrue(writer != ProcessHandle.current().pid(), "verify must run in a different JVM than write");
                for (String line : lines.subList(1, lines.size())) {
                    String[] p = line.split(" ");
                    BlockPos pos = new BlockPos(Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2]));
                    world.getChunk(new ChunkPos(pos).x, new ChunkPos(pos).z);
                    Identifier actual = Registries.BLOCK.getId(world.getBlockState(pos).getBlock());
                    context.assertTrue(actual.toString().equals(p[3]), "after restart " + pos + " should be " + p[3] + " but is " + actual);
                }
                context.assertTrue(count(dimensionDir(world.getServer()).resolve("region"), ".mca") == 0, "still no vanilla .mca files");
                context.complete();
            }
            case "killWrite", "killVerify" -> context.complete();   // other scripts' lifetimes
            default -> context.throwGameTestException("restartKeepsEdits needs two server lifetimes: run scripts/run_gametest.py (phase was '" + phase + "')");
        }
    }
}
