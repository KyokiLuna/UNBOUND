package dev.kyoki.unbound.gametest;

import static dev.kyoki.unbound.gametest.RebaseHarness.*;

import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.frame.PhysicalCache;
import dev.kyoki.unbound.frame.RebaseEngine;
import dev.kyoki.unbound.pager.mc.PristineTerrainChunk;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigInteger;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtList;
import net.minecraft.nbt.NbtOps;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.ChunkSerializer;
import net.minecraft.world.LightType;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.world.chunk.PalettedContainer;

/**
 * A real nonvoid terrain record is elided, regenerated beside saved edits, then edited and reopened in another JVM.
 * The test-only profile copies vanilla's complete overworld noise router and surface rules, through the registered
 * logical generator and atlas. Its fixed biome has no features/carvers/spawns; aquifers, veins and mob population
 * are disabled, and the fluid is AIR below sea level -64. This proves the strict no-pending-work subset. Default
 * overworld aquifer chunks remain uncertain and persist when the production source guard rejects them.
 */
public final class PristineTerrainGameTest implements FabricGameTest {
    private static final int[][] CANDIDATES = {{31, 37}, {127, 193}, {-233, 389}, {509, -613},
            {-787, -887}, {1049, 1153}, {-1409, 1543}, {1789, -1867}};

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void pristineTerrainRegeneratesBesideEdits(TestContext context) {
        if (skip(context, "pristineTerrainRegeneratesBesideEdits", "single", "write", "verify")) return;
        ServerWorld world = GenerationGameTest.world(context, GenerationGameTest.key("testgenterrainelision"));
        Path marker = RebaseEngine.dimensionDir(world.getServer(), world.getRegistryKey()).resolve("unbound-terrain-pristine-fixture.nbt");
        NbtCompound[] fixture = {new NbtCompound()};
        FrameState[] selected = new FrameState[1];
        ChunkPos[] target = new ChunkPos[1];
        BlockPos[] neighborEdit = new BlockPos[1], targetEdit = new BlockPos[1];
        NbtCompound[] reference = new NbtCompound[1];
        CompletableFuture<RebaseEngine.Result>[] result = new CompletableFuture[1];
        int[] attempt = {0};
        List<Step> steps = new ArrayList<>();
        steps.add(once(() -> {
            calm(world.getServer());
            selected[0] = state(world);
            context.assertTrue(selected[0].ySector().signum() == 0, "ordinary terrain fixture requires the vanilla source slab");
            if (phase().equals("verify")) {
                fixture[0] = read(marker);
                context.assertTrue(fixture[0].getLong("writerPid") != ProcessHandle.current().pid(), "terrain edit verification requires another JVM");
                context.assertTrue(FrameState.fromJson(fixture[0].getString("frame")).equals(selected[0]), "terrain fixture frame survived the JVM restart");
                target[0] = new ChunkPos(fixture[0].getInt("chunkX"), fixture[0].getInt("chunkZ"));
                neighborEdit[0] = pos(fixture[0], "neighbor");
                targetEdit[0] = pos(fixture[0], "target");
            }
        }));
        if (phase().equals("verify")) {
            steps.add(once(() -> {
                assertRecord(context, world, target[0], true, "edited terrain target after another JVM");
                assertRecord(context, world, new ChunkPos(neighborEdit[0]), true, "edited neighbor after another JVM");
                world.getChunk(target[0].x, target[0].z);
                world.getChunk(neighborEdit[0].getX() >> 4, neighborEdit[0].getZ() >> 4);
                assertEdits(context, world, fixture[0], neighborEdit[0], targetEdit[0], true);
            }));
        } else {
            steps.add(() -> {
                if (attempt[0] == CANDIDATES.length) throw new IllegalStateException(
                        "No production pristine baseline among eight fixed ordinary terrain candidates; eligibility was not weakened");
                int[] candidate = CANDIDATES[attempt[0]++];
                GenerationGameTest.generated(world, candidate[0], candidate[1]);
                var chunk = world.getChunk(candidate[0], candidate[1]);
                if (((PristineTerrainChunk.TrackedChunk) chunk).unbound$pristineBaseline() == null) {
                    dev.kyoki.unbound.Unbound.LOGGER.info("P4.7 ordinary candidate {},{} rejected by production baseline ({}/8)", candidate[0], candidate[1], attempt[0]);
                    return false;
                }
                target[0] = chunk.getPos();
                long solidSections = java.util.Arrays.stream(chunk.getSectionArray()).filter(section -> !section.isEmpty()).count();
                context.assertTrue(solidSections >= 4, "safe ordinary terrain fixture must contain real nonvoid generated terrain in at least four sections");
                dev.kyoki.unbound.Unbound.LOGGER.info("P4.7 ordinary terrain fixture selected actual pristine baseline {} ({}/8)", target[0], attempt[0]);
                return true;
            });
            steps.add(until(() -> GenerationGameTest.entitiesReady(world, target[0].x, target[0].z)
                    && GenerationGameTest.entitiesReady(world, target[0].x + 1, target[0].z)));
            steps.add(once(() -> {
                context.assertTrue(GeneratedEntitySnapshot.capture(world, target[0].x, target[0].z).isEmpty(), "pristine terrain candidate contains loaded entities");
                reference[0] = GenerationGameTest.generated(world, target[0].x, target[0].z);
                assertPaletteNbt(context, world, target[0]);
                save(world, target[0]);
                assertRecord(context, world, target[0], false, "fresh pristine ordinary terrain");
                neighborEdit[0] = room(world, new ChunkPos(target[0].x + 1, target[0].z));
                targetEdit[0] = room(world, target[0]);
                world.setBlockState(neighborEdit[0], Blocks.DIAMOND_BLOCK.getDefaultState());
                BlockPos chestPos = neighborEdit[0].up(2);
                world.setBlockState(chestPos, Blocks.CHEST.getDefaultState());
                BlockEntity chest = world.getBlockEntity(chestPos);
                context.assertTrue(chest != null, "neighbor fixture chest has no block entity");
                NbtCompound chestNbt = chest.createNbt();
                chestNbt.putString("CustomName", "{\"text\":\"pristine regeneration neighbor\"}");
                NbtCompound emeralds = new NbtCompound();
                emeralds.putByte("Slot", (byte) 0); emeralds.putString("id", "minecraft:emerald"); emeralds.putByte("Count", (byte) 17);
                NbtList items = new NbtList(); items.add(emeralds); chestNbt.put("Items", items);
                chest.readNbt(chestNbt); chest.markDirty();
                fixture[0].put("neighborChest", chest.createNbt());
                save(world, target[0], new ChunkPos(neighborEdit[0]));
                assertRecord(context, world, target[0], false, "pristine target beside an edited neighbor");
                assertRecord(context, world, new ChunkPos(neighborEdit[0]), true, "edited neighboring terrain");
                result[0] = engine(world).requestUnoccupied(world, selected[0].moved(BigInteger.ONE, BigInteger.ZERO, BigInteger.ZERO));
            }));
            steps.add(until(() -> result[0].isDone()));
            steps.add(once(() -> {
                context.assertTrue(result[0].join().ok(), "purge terrain working set: " + result[0].join().message());
                result[0] = engine(world).requestUnoccupied(world, selected[0]);
            }));
            steps.add(until(() -> result[0].isDone()));
            steps.add(once(() -> {
                context.assertTrue(result[0].join().ok(), "restore terrain frame: " + result[0].join().message());
                assertRecord(context, world, target[0], false, "pristine target before actual regeneration");
                // Load the saved edited neighbor first, so regeneration is tested against its real live state.
                world.getChunk(neighborEdit[0].getX() >> 4, neighborEdit[0].getZ() >> 4);
                GenerationGameTest.compare(context, reference[0], GenerationGameTest.generated(world, target[0].x, target[0].z),
                        "ordinary pristine terrain regenerated beside persisted block and block-entity edits");
                assertEdits(context, world, fixture[0], neighborEdit[0], targetEdit[0], false);
            }));
            steps.add(until(() -> GenerationGameTest.entitiesReady(world, target[0].x, target[0].z)));
            steps.add(once(() -> {
                context.assertTrue(GeneratedEntitySnapshot.capture(world, target[0].x, target[0].z).isEmpty(), "regenerated pristine terrain gained entities");
                save(world, target[0], new ChunkPos(neighborEdit[0]));
                assertRecord(context, world, target[0], false, "regenerated pristine ordinary terrain");
                world.setBlockState(targetEdit[0], Blocks.EMERALD_BLOCK.getDefaultState());
                save(world, target[0], new ChunkPos(neighborEdit[0]));
                assertRecord(context, world, target[0], true, "edited formerly pristine terrain target");
                assertEdits(context, world, fixture[0], neighborEdit[0], targetEdit[0], true);
                fixture[0].putInt("chunkX", target[0].x); fixture[0].putInt("chunkZ", target[0].z);
                fixture[0].putString("frame", selected[0].toJson());
                fixture[0].putLong("writerPid", ProcessHandle.current().pid());
                fixture[0].put("freshReference", reference[0]);
                putPos(fixture[0], "neighbor", neighborEdit[0]); putPos(fixture[0], "target", targetEdit[0]);
                write(marker, fixture[0]);
            }));
        }
        // Both lifetimes finish with real flush/purge, then leave the recorded frame selected.
        steps.add(once(() -> result[0] = engine(world).requestUnoccupied(world, selected[0].moved(BigInteger.ONE, BigInteger.ZERO, BigInteger.ZERO))));
        steps.add(until(() -> result[0].isDone()));
        steps.add(once(() -> {
            context.assertTrue(result[0].join().ok(), "retire terrain fixture working set: " + result[0].join().message());
            result[0] = engine(world).requestUnoccupied(world, selected[0]);
        }));
        steps.add(until(() -> result[0].isDone()));
        steps.add(once(() -> context.assertTrue(result[0].join().ok(), "leave recorded terrain frame selected: " + result[0].join().message())));
        run(context, steps);
    }

    /** Finite fixture search: replace only dark opaque interior blocks, preserving the target's light boundary. */
    private static BlockPos room(ServerWorld world, ChunkPos chunk) {
        for (int y : new int[]{-58, -54, -50, -46, -42}) for (int z : new int[]{4, 8, 12}) for (int x : new int[]{4, 8, 12}) {
            BlockPos pos = new BlockPos(chunk.getStartX() + x, y, chunk.getStartZ() + z);
            boolean enclosed = true;
            for (BlockPos center : List.of(pos, pos.up(2))) {
                enclosed &= world.getBlockState(center).isOpaqueFullCube(world, center)
                        && world.getBlockEntity(center) == null && world.getLightLevel(LightType.SKY, center) == 0
                        && world.getLightLevel(LightType.BLOCK, center) == 0;
                for (Direction direction : Direction.values()) {
                    BlockPos next = center.offset(direction);
                    enclosed &= world.getBlockState(next).isOpaqueFullCube(world, next) && world.getBlockEntity(next) == null;
                }
            }
            if (enclosed) return pos;
        }
        throw new IllegalStateException("No dark opaque fixture room in fixed 45-position search for " + chunk);
    }

    private static void assertEdits(TestContext context, ServerWorld world, NbtCompound fixture, BlockPos neighbor, BlockPos target, boolean targetEdited) {
        context.assertTrue(world.getBlockState(neighbor).isOf(Blocks.DIAMOND_BLOCK), "neighbor diamond edit was changed by terrain regeneration");
        context.assertTrue(world.getBlockState(neighbor.up(2)).isOf(Blocks.CHEST), "neighbor chest block was changed by terrain regeneration");
        BlockEntity chest = world.getBlockEntity(neighbor.up(2));
        context.assertTrue(chest != null && chest.createNbt().equals(fixture.getCompound("neighborChest")), "neighbor chest contents/name changed during regeneration or restart");
        if (targetEdited) context.assertTrue(world.getBlockState(target).isOf(Blocks.EMERALD_BLOCK), "edited formerly pristine target did not persist");
        assertPaletteNbt(context, world, new ChunkPos(target));
        assertPaletteNbt(context, world, new ChunkPos(neighbor));
    }

    /** Compare the actual chunk serializer with independent codec calls for each live section. */
    private static void assertPaletteNbt(TestContext context, ServerWorld world, ChunkPos pos) {
        var chunk = world.getChunk(pos.x, pos.z);
        var serialized = ChunkSerializer.serialize(world, chunk).getList("sections", 10);
        var blocks = PalettedContainer.createPalettedContainerCodec(Block.STATE_IDS, BlockState.CODEC,
                PalettedContainer.PaletteProvider.BLOCK_STATE, Blocks.AIR.getDefaultState());
        var registry = world.getRegistryManager().get(RegistryKeys.BIOME);
        var biomes = PalettedContainer.createReadableContainerCodec(registry.getIndexedEntries(), registry.createEntryCodec(),
                PalettedContainer.PaletteProvider.BIOME, registry.entryOf(BiomeKeys.PLAINS));
        boolean[] seen = new boolean[chunk.getSectionArray().length];
        for (int i = 0; i < serialized.size(); i++) {
            var tag = serialized.getCompound(i);
            int index = chunk.sectionCoordToIndex(tag.getByte("Y"));
            if (index < 0 || index >= seen.length) continue; // Extra light layers.
            context.assertTrue(!seen[index], "duplicate serialized section " + index);
            seen[index] = true;
            var section = chunk.getSection(index);
            context.assertTrue(blocks.encodeStart(NbtOps.INSTANCE, section.getBlockStateContainer()).result().orElseThrow()
                    .equals(tag.get("block_states")), "block palette changed at " + pos + " section " + index);
            context.assertTrue(biomes.encodeStart(NbtOps.INSTANCE, section.getBiomeContainer()).result().orElseThrow()
                    .equals(tag.get("biomes")), "biome palette changed at " + pos + " section " + index);
        }
        for (int i = 0; i < seen.length; i++) context.assertTrue(seen[i], "missing serialized section " + i);
    }

    private static void save(ServerWorld world, ChunkPos... chunks) {
        for (ChunkPos chunk : chunks) world.getChunk(chunk.x, chunk.z).setNeedsSaving(true);
        world.save(null, true, false);
        ((PhysicalCache) world).unbound$flushPhysical();
        world.getChunkManager().threadedAnvilChunkStorage.completeAll();
    }

    private static void assertRecord(TestContext context, ServerWorld world, ChunkPos chunk, boolean present, String state) {
        context.assertTrue(world.getChunkManager().threadedAnvilChunkStorage.getNbt(chunk).join().isPresent() == present,
                state + (present ? " has no saved record" : " retained a saved record"));
    }

    private static BlockPos pos(NbtCompound nbt, String prefix) { return new BlockPos(nbt.getInt(prefix + "X"), nbt.getInt(prefix + "Y"), nbt.getInt(prefix + "Z")); }
    private static void putPos(NbtCompound nbt, String prefix, BlockPos pos) {
        nbt.putInt(prefix + "X", pos.getX()); nbt.putInt(prefix + "Y", pos.getY()); nbt.putInt(prefix + "Z", pos.getZ());
    }
    private static NbtCompound read(Path path) {
        try { return NbtIo.readCompressed(path.toFile()); } catch (IOException e) { throw new UncheckedIOException(e); }
    }
    private static void write(Path path, NbtCompound nbt) {
        try { NbtIo.writeCompressed(nbt, path.toFile()); } catch (IOException e) { throw new UncheckedIOException(e); }
    }
}
