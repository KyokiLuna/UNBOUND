package dev.kyoki.unbound.gametest;

import static dev.kyoki.unbound.gametest.RebaseHarness.*;

import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.frame.RebaseEngine;
import dev.kyoki.unbound.spatial.FrameConstants;
import dev.kyoki.unbound.worldgen.GenerationNbtProjection;
import dev.kyoki.unbound.worldgen.GenerationRawSource;
import dev.kyoki.unbound.worldgen.LogicalChunkGenerator;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.structure.StructureContext;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.ChunkSectionPos;
import net.minecraft.world.StructurePresence;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.ProtoChunk;

/** Locate's actual STARTS-stage path must work before any target FEATURES/FULL work, in tall and partial windows. */
public final class GenerationStartsGameTest implements FabricGameTest {
    private static final Identifier STRUCTURE = new Identifier("unbound", "geometry_fixture_temple");

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void genStructureStarts(TestContext c) {
        if (skip(c, "genStructureStarts", "single", "verify")) return;
        var zero = GenerationGameTest.world(c, GenerationGameTest.key("testgenstartszero"));
        GenerationStructureGameTest.Fixture[] selected = new GenerationStructureGameTest.Fixture[1];
        NbtCompound[] expected = new NbtCompound[1];
        List<Step> steps = new ArrayList<>();
        steps.add(once(() -> {
            calm(zero.getServer());
            selected[0] = GenerationStructureGameTest.selectFixture(c, zero);
            var generator = (LogicalChunkGenerator)zero.getChunkManager().getChunkGenerator();
            var header = new GenerationRawSource(generator, zero, generator.context()).structures(selected[0].x(), selected[0].z());
            var structure = zero.getRegistryManager().get(RegistryKeys.STRUCTURE).get(STRUCTURE);
            expected[0] = header.getStructureStart(structure).toNbt(StructureContext.from(zero), header.getPos());
        }));
        for (int sector : new int[]{0, 1, -1}) {
            var world = sector == 0 ? zero : GenerationGameTest.world(c,
                    GenerationGameTest.key(sector > 0 ? "testgenstartsplus" : "testgenstartsminus"));
            CompletableFuture<RebaseEngine.Result>[] move = new CompletableFuture[1];
            steps.add(once(() -> move[0] = engine(world).requestUnoccupied(world,
                    new FrameState(state(world).origin(), BigInteger.valueOf(sector)))));
            steps.add(until(() -> move[0].isDone()));
            steps.add(once(() -> {
                c.assertTrue(move[0].join().ok(), "STARTS fixture frame: " + move[0].join().message());
                ChunkPos pos = new ChunkPos(selected[0].x(), selected[0].z());
                var chunk = world.getChunk(pos.x, pos.z, ChunkStatus.STRUCTURE_STARTS);
                c.assertTrue(chunk instanceof ProtoChunk && chunk.getStatus() == ChunkStatus.STRUCTURE_STARTS,
                        "lookup regression must exercise only fresh STARTS, never an already-generated FULL chunk");
                var structure = world.getRegistryManager().get(RegistryKeys.STRUCTURE).get(STRUCTURE);
                var start = world.getStructureAccessor().getStructureStart(ChunkSectionPos.from(chunk), structure, chunk);
                c.assertTrue(start != null && start.hasChildren(), "native STARTS lookup lost the valid canonical structure in slab " + sector);
                NbtCompound actual = start.toNbt(StructureContext.from(world), pos);
                actual = GenerationNbtProjection.structureStart(actual, sector * FrameConstants.Y_SECTOR_BLOCKS);
                c.assertTrue(expected[0].equals(actual), "STARTS header must project back to the identical source metadata in slab " + sector);
                for (var section : chunk.getSectionArray()) c.assertTrue(section.isEmpty(), "STARTS lookup must not run target terrain generation");
                c.assertTrue(((ProtoChunk)chunk).getEntities().isEmpty() && chunk.getBlockEntityPositions().isEmpty()
                                && chunk.getBlockTickScheduler().getTickCount() == 0 && chunk.getFluidTickScheduler().getTickCount() == 0,
                        "STARTS lookup must not populate target entity or scheduled state");
            }));
            // ServerWorld.cacheStructures:1490-1492 queues locator publication on the server thread.
            // The native STARTS future can finish before that separate task runs; yield while keeping the strict cache assertion.
            int[] cacheChecks = {0};
            steps.add(until(() -> {
                ChunkPos pos = new ChunkPos(selected[0].x(), selected[0].z());
                var structure = world.getRegistryManager().get(RegistryKeys.STRUCTURE).get(STRUCTURE);
                StructurePresence presence = world.getStructureAccessor().getStructurePresence(pos, structure, false);
                cacheChecks[0]++;
                if (cacheChecks[0] == 1 || presence == StructurePresence.START_PRESENT)
                    dev.kyoki.unbound.Unbound.LOGGER.info("P4.6 native STARTS cache slab={} presence={} publicationCheck={}", sector, presence, cacheChecks[0]);
                c.assertTrue(presence == StructurePresence.START_PRESENT || cacheChecks[0] < 100,
                        "native STARTS cache did not publish before FEATURES in slab " + sector + "; actual=" + presence);
                return presence == StructurePresence.START_PRESENT;
            }));
        }
        // Only after every slab has proved a pure STARTS lookup, let native locate's reference mutation precede FULL.
        steps.add(once(() -> {
            ChunkPos pos = new ChunkPos(selected[0].x(), selected[0].z());
            var structure = zero.getRegistryManager().get(RegistryKeys.STRUCTURE).get(STRUCTURE);
            var chunk = zero.getChunk(pos.x, pos.z, ChunkStatus.STRUCTURE_STARTS);
            var start = zero.getStructureAccessor().getStructureStart(ChunkSectionPos.from(chunk), structure, chunk);
            int references = start.getReferences();
            zero.getStructureAccessor().incrementReferences(start);
            c.assertTrue(start.getReferences() == references + 1, "native locate must increment the real STARTS reference counter");
            var generator = (LogicalChunkGenerator)zero.getChunkManager().getChunkGenerator();
            generator.setStructureStarts(zero.getRegistryManager(), zero.getChunkManager().getStructurePlacementCalculator(),
                    zero.getStructureAccessor(), chunk, zero.getStructureTemplateManager());
            c.assertTrue(chunk.getStructureStart(structure).getReferences() == references + 1,
                    "re-entering projected header publication must retain native locate's reference increment");
            var full = zero.getChunk(pos.x, pos.z);
            c.assertTrue(full.getStatus() == ChunkStatus.FULL && full.getStructureStart(structure).getReferences() == references + 1,
                    "canonical FEATURES projection must preserve the STARTS-stage reference counter through FULL");
        }));
        run(c, steps);
    }
}
