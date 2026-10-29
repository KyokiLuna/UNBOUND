package dev.kyoki.unbound.gametest;

import static dev.kyoki.unbound.gametest.RebaseHarness.*;

import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.frame.RebaseEngine;
import dev.kyoki.unbound.spatial.FrameConstants;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.BlockState;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.StringNbtReader;
import dev.kyoki.unbound.worldgen.GenerationNbtProjection;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.LightType;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.chunk.WorldChunk;

/** Exact FULL-chunk overlap proof: includes native surface, carvers, features, biome palettes and both lights. */
public final class GenerationOverlapGameTest implements FabricGameTest {
    private static final int CX = 31, CZ = 37, BOTTOM = -64, TOP = 320;
    private record Snapshot(BlockState[] blocks, RegistryEntry<Biome>[] biomes, int[] sky, int[] block) { }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void genVerticalOverlap(TestContext c) {
        if (skip(c, "genVerticalOverlap", "single", "verify")) return;
        Snapshot[] reference = new Snapshot[1];
        List<String>[] referenceEntities = new List[1];
        List<Step> steps = new ArrayList<>();
        steps.add(once(() -> {
            ServerWorld world = GenerationGameTest.world(c, GenerationGameTest.A);
            calm(world.getServer());
            GenerationGameTest.generated(world, CX, CZ);
            reference[0] = capture(world);
        }));
        steps.add(until(() -> GenerationGameTest.entitiesReady(GenerationGameTest.world(c, GenerationGameTest.A), CX, CZ)));
        steps.add(once(() -> referenceEntities[0] = GeneratedEntitySnapshot.capture(GenerationGameTest.world(c, GenerationGameTest.A), CX, CZ)));
        for (int sector : new int[]{1, -1}) {
            ServerWorld world = GenerationGameTest.world(c, GenerationGameTest.key(sector > 0 ? "testgenvplus" : "testgenvminus"));
            CompletableFuture<RebaseEngine.Result>[] moved = new CompletableFuture[1];
            steps.add(once(() -> moved[0] = engine(world).requestUnoccupied(world,
                    new FrameState(state(world).origin(), BigInteger.valueOf(sector)))));
            steps.add(until(() -> moved[0].isDone()));
            steps.add(once(() -> {
                c.assertTrue(moved[0].join().ok(), "adjacent slab transaction: " + moved[0].join().message());
                GenerationGameTest.generated(world, CX, CZ);
                WorldChunk chunk = world.getChunk(CX, CZ);
                c.assertTrue(chunk.isLightOn(), "adjacent slab reached FULL lighting");
                int offset = sector * FrameConstants.Y_SECTOR_BLOCKS;
                int lo = Math.max(BOTTOM, world.getBottomY() + offset);
                int hi = Math.min(TOP, world.getTopY() + offset);
                var pos = new BlockPos.Mutable();
                for (int y = lo; y < hi; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                    int index = index(x, y, z), physicalY = y - offset;
                    pos.set(CX * 16 + x, physicalY, CZ * 16 + z);
                    String at = " logical " + pos.getX() + "," + y + "," + pos.getZ() + " slab " + sector;
                    c.assertTrue(reference[0].blocks[index] == world.getBlockState(pos), "generated blocks differ at" + at);
                    c.assertTrue(reference[0].biomes[index].equals(chunk.getBiomeForNoiseGen(pos.getX() >> 2, physicalY >> 2, pos.getZ() >> 2)), "biome palette differs at" + at);
                    c.assertTrue(reference[0].sky[index] == world.getLightLevel(LightType.SKY, pos), "skylight differs at" + at);
                    c.assertTrue(reference[0].block[index] == world.getLightLevel(LightType.BLOCK, pos), "block light differs at" + at);
                }
                for (int i = 0; i < chunk.getSectionArray().length; i++) {
                    int physicalBottom = world.getBottomY() + i * 16;
                    if (physicalBottom + 16 <= BOTTOM - offset || physicalBottom >= TOP - offset)
                        c.assertTrue(chunk.getSectionArray()[i].isEmpty(), "terrain leaked outside the logical vanilla band");
                }
            }));
            steps.add(until(() -> GenerationGameTest.entitiesReady(world, CX, CZ)));
            steps.add(once(() -> {
                int offset = sector * FrameConstants.Y_SECTOR_BLOCKS;
                int lo = Math.max(BOTTOM, world.getBottomY() + offset), hi = Math.min(TOP, world.getTopY() + offset);
                List<String> expected = new ArrayList<>(), actual = new ArrayList<>();
                for (String value : referenceEntities[0]) {
                    NbtCompound nbt = parse(value);
                    double y = nbt.getList("Pos", NbtElement.DOUBLE_TYPE).getDouble(1);
                    if (y >= lo && y < hi) expected.add(value);
                }
                for (String value : GeneratedEntitySnapshot.capture(world, CX, CZ))
                    actual.add(GenerationNbtProjection.entity(parse(value), offset).asString());
                expected.sort(String::compareTo); actual.sort(String::compareTo);
                c.assertTrue(expected.equals(actual), "canonical generated entity NBT differs in slab " + sector + " (" + expected.size() + " vs " + actual.size() + ")");
            }));
        }
        run(c, steps);
    }

    private static NbtCompound parse(String value) {
        try { return StringNbtReader.parse(value); }
        catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) { throw new IllegalStateException("Serialized generated entity could not be parsed", e); }
    }

    private static int index(int x, int y, int z) { return ((y - BOTTOM) * 16 + z) * 16 + x; }

    private static Snapshot capture(ServerWorld world) {
        int size = (TOP - BOTTOM) * 256;
        var blocks = new BlockState[size];
        RegistryEntry<Biome>[] biomes = new RegistryEntry[size];
        int[] sky = new int[size], block = new int[size];
        WorldChunk chunk = world.getChunk(CX, CZ);
        var pos = new BlockPos.Mutable();
        for (int y = BOTTOM; y < TOP; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
            int index = index(x, y, z);
            pos.set(CX * 16 + x, y, CZ * 16 + z);
            blocks[index] = world.getBlockState(pos);
            biomes[index] = chunk.getBiomeForNoiseGen(pos.getX() >> 2, y >> 2, pos.getZ() >> 2);
            sky[index] = world.getLightLevel(LightType.SKY, pos);
            block[index] = world.getLightLevel(LightType.BLOCK, pos);
        }
        return new Snapshot(blocks, biomes, sky, block);
    }
}
