package dev.kyoki.unbound.gametest;

import static dev.kyoki.unbound.gametest.RebaseHarness.*;

import dev.kyoki.unbound.frame.RebaseEngine;
import dev.kyoki.unbound.spatial.FrameConstants;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;

/** A private biome guarantees a real 21x21 temple spanning four native chunks without changing other test worlds. */
public final class GenerationStructureGameTest implements FabricGameTest {
    private static final String STRUCTURE = "unbound:geometry_fixture_temple";

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void genStraddlingStructure(TestContext c) {
        if (skip(c, "genStraddlingStructure", "single", "verify")) return;
        ServerWorld a = GenerationGameTest.world(c, GenerationGameTest.key("testgenstructurea"));
        ServerWorld b = GenerationGameTest.world(c, GenerationGameTest.key("testgenstructureb"));
        NbtCompound[] reference = new NbtCompound[4];
        CompletableFuture<RebaseEngine.Result>[] move = new CompletableFuture[1];
        List<Step> steps = new ArrayList<>();
        steps.add(once(() -> { calm(a.getServer()); move[0] = engine(b).request(b, 1, -1, 0); }));
        steps.add(until(() -> move[0].isDone()));
        steps.add(once(() -> {
            c.assertTrue(move[0].join().ok(), "structure fixture frame transaction: " + move[0].join().message());
            // spacing32-separation31 leaves zero random placement offset: logical chunk0 is guaranteed.
            for (int z = 0; z < 2; z++) for (int x = 0; x < 2; x++) GenerationGameTest.generated(a, x, z);
            for (int z = 1; z >= 0; z--) for (int x = 1; x >= 0; x--)
                GenerationGameTest.generated(b, x - FrameConstants.SECTOR_CHUNKS, z + FrameConstants.SECTOR_CHUNKS);
            for (int z = 0; z < 2; z++) for (int x = 0; x < 2; x++) reference[z * 2 + x] = GenerationGameTest.generated(a, x, z);
            assertCompletedTemple(c, reference[0]);
            for (int z = 0; z < 2; z++) for (int x = 0; x < 2; x++)
                GenerationGameTest.compare(c, reference[z * 2 + x], GenerationGameTest.generated(b,
                        x - FrameConstants.SECTOR_CHUNKS, z + FrameConstants.SECTOR_CHUNKS), "straddling temple chunk " + x + "," + z);
            assertCompletedTemple(c, GenerationGameTest.generated(b, -FrameConstants.SECTOR_CHUNKS, FrameConstants.SECTOR_CHUNKS));
        }));
        run(c, steps);
    }

    private static void assertCompletedTemple(TestContext c, NbtCompound chunk) {
        NbtCompound start = chunk.getCompound("structures").getCompound("starts").getCompound(STRUCTURE);
        c.assertTrue(start.getString("id").equals(STRUCTURE), "fixture must produce its real native structure start");
        var children = start.getList("Children", NbtElement.COMPOUND_TYPE);
        c.assertTrue(children.size() == 1, "fixture temple has one real native piece");
        NbtCompound piece = children.getCompound(0);
        int[] bounds = piece.getIntArray("BB");
        c.assertTrue(bounds.length == 6 && bounds[3] >= 16 && bounds[5] >= 16, "real temple must cross both native chunk boundaries");
        c.assertTrue(piece.getInt("HPos") >= 0, "completed structure must persist initialized terrain height");
        for (int chest = 0; chest < 4; chest++)
            c.assertTrue(piece.getBoolean("hasPlacedChest" + chest), "completed structure must persist chest flag " + chest);
        c.assertTrue(chunk.getList("block_entities", NbtElement.COMPOUND_TYPE).size() >= 4,
                "start chunk must retain the four actual generated temple chests");
    }
}
