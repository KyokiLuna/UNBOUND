package dev.kyoki.unbound.gametest;

import static dev.kyoki.unbound.gametest.RebaseHarness.*;

import dev.kyoki.unbound.frame.RebaseEngine;
import dev.kyoki.unbound.spatial.FrameConstants;
import dev.kyoki.unbound.worldgen.GenerationRawSource;
import dev.kyoki.unbound.worldgen.LogicalChunkGenerator;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.util.Identifier;
import net.minecraft.world.HeightLimitView;
import net.minecraft.world.Heightmap;
import net.minecraft.structure.StructureContext;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;

/** A private biome guarantees a real 21x21 temple spanning four native chunks without changing other test worlds. */
public final class GenerationStructureGameTest implements FabricGameTest {
    private static final String STRUCTURE = "unbound:geometry_fixture_temple";
    private record Fixture(int x, int z) { }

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
            // Placement is exact at these cell anchors, but native BasicTempleStructure still rejects ocean terrain.
            // Select from at most16 fixed anchors using real native STRUCTURE_STARTS before asking for any FULL chunks.
            Fixture fixture = selectFixture(c, a);
            for (int z = 0; z < 2; z++) for (int x = 0; x < 2; x++) GenerationGameTest.generated(a, fixture.x() + x, fixture.z() + z);
            for (int z = 1; z >= 0; z--) for (int x = 1; x >= 0; x--)
                GenerationGameTest.generated(b, fixture.x() + x - FrameConstants.SECTOR_CHUNKS, fixture.z() + z + FrameConstants.SECTOR_CHUNKS);
            for (int z = 0; z < 2; z++) for (int x = 0; x < 2; x++) reference[z * 2 + x] = GenerationGameTest.generated(a, fixture.x() + x, fixture.z() + z);
            assertCompletedTemple(c, reference[0]);
            for (int z = 0; z < 2; z++) for (int x = 0; x < 2; x++)
                GenerationGameTest.compare(c, reference[z * 2 + x], GenerationGameTest.generated(b,
                        fixture.x() + x - FrameConstants.SECTOR_CHUNKS, fixture.z() + z + FrameConstants.SECTOR_CHUNKS), "straddling temple chunk " + x + "," + z);
            assertCompletedTemple(c, GenerationGameTest.generated(b, fixture.x() - FrameConstants.SECTOR_CHUNKS, fixture.z() + FrameConstants.SECTOR_CHUNKS));
        }));
        run(c, steps);
    }

    private static Fixture selectFixture(TestContext c, ServerWorld world) {
        c.assertTrue(world.getChunkManager().getChunkGenerator() instanceof LogicalChunkGenerator, "structure fixture needs the production generator");
        var generator = (LogicalChunkGenerator)world.getChunkManager().getChunkGenerator();
        var structure = world.getRegistryManager().get(RegistryKeys.STRUCTURE).get(new Identifier(STRUCTURE));
        c.assertTrue(structure != null, "fixture structure must be registered");
        var source = new GenerationRawSource(generator, world, generator.context());
        int[] cells = {0, 1, -1, 2};
        int searched = 0;
        for (int z : cells) for (int x : cells) {
            int cx = x * 32, cz = z * 32;
            var header = source.structures(cx, cz);
            var start = header.getStructureStart(structure);
            searched++;
            var shape = generator.settings().value().generationShapeConfig();
            var view = HeightLimitView.create(shape.minimumY(), shape.height());
            int minimumGround = source.context().call(() -> {
                int minimum = Integer.MAX_VALUE;
                for (int dz : new int[]{0, 21}) for (int dx : new int[]{0, 21})
                    minimum = Math.min(minimum, generator.getHeightInGround(cx * 16 + dx, cz * 16 + dz,
                            Heightmap.Type.WORLD_SURFACE_WG, view, world.getChunkManager().getNoiseConfig()));
                return minimum;
            });
            dev.kyoki.unbound.Unbound.LOGGER.info("P4.7 temple fixture anchor {},{} native ground={} sea={} valid={}",
                    cx, cz, minimumGround, generator.getSeaLevel(), start != null && start.hasChildren());
            if (start != null && start.hasChildren()) {
                dev.kyoki.unbound.Unbound.LOGGER.info("P4.7 temple fixture selected {},{} after {} native candidates; header={}",
                        cx, cz, searched, start.toNbt(StructureContext.from(world), header.getPos()));
                return new Fixture(cx, cz);
            }
        }
        throw new IllegalStateException("No native terrain-valid temple in16 fixed placement cells; see ground/sea diagnostics");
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
