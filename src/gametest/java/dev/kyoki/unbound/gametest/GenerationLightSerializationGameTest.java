package dev.kyoki.unbound.gametest;

import static dev.kyoki.unbound.gametest.RebaseHarness.*;

import com.mojang.datafixers.util.Either;
import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.frame.RebaseEngine;
import java.lang.reflect.InvocationTargetException;
import java.math.BigInteger;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.server.world.ChunkHolder;
import net.minecraft.server.world.ServerLightingProvider;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.ChunkSectionPos;
import net.minecraft.world.ChunkSerializer;
import net.minecraft.world.LightType;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ChunkNibbleArray;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.chunk.UpgradeData;
import net.minecraft.world.chunk.WrapperProtoChunk;

/** Actual serialization must preserve native sparse sky semantics without encoding allocation history. */
public final class GenerationLightSerializationGameTest implements FabricGameTest {
    private static final int CX = 19, CZ = 21, MIDDLE_SECTION = 4;

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void genSkySerializationAfterColumnBecomesEmpty(TestContext c) {
        if (skip(c, "genSkySerializationAfterColumnBecomesEmpty", "single", "verify")) return;
        ServerWorld world = GenerationGameTest.world(c, GenerationGameTest.key("testgenlightserializationempty"));
        @SuppressWarnings("unchecked") CompletableFuture<RebaseEngine.Result>[] move = new CompletableFuture[1];
        run(c, List.of(
                once(() -> {
                    calm(world.getServer());
                    move[0] = engine(world).requestUnoccupied(world,
                            new FrameState(state(world).origin(), BigInteger.valueOf(488)));
                }),
                until(() -> move[0].isDone()),
                once(() -> {
                    c.assertTrue(move[0].join().ok(), "select empty restored column: " + move[0].join().message());
                    GenerationGameTest.generated(world, CX, CZ);
                    var chunk = world.getChunk(CX, CZ);
                    for (var section : chunk.getSectionArray()) c.assertTrue(section.isEmpty(), "fixture starts in a real empty stratum");
                    var edit = new BlockPos(CX * 16 + 8, 100, CZ * 16 + 8);
                    set(world, edit, Blocks.DIAMOND_BLOCK.getDefaultState());
                    GenerationLightBarrier.awaitNeighborhood(world, CX, CZ);
                    c.assertTrue(world.getLightLevel(LightType.SKY, edit.down()) == 14,
                            "actual diamond must cast a native skylight shadow before saving");
                    LightField shadow = LightField.capture(world);
                    NbtCompound saved = ChunkSerializer.serialize(world, chunk).copy(), immutableInput = saved.copy();
                    restore(c, world, saved, shadow, geometry(chunk));

                    set(world, edit, Blocks.AIR.getDefaultState());
                    GenerationLightBarrier.awaitNeighborhood(world, CX, CZ);
                    for (var section : chunk.getSectionArray()) c.assertTrue(section.isEmpty(), "diamond removal must restore actual empty geometry");
                    LightField empty = LightField.capture(world);
                    for (byte value : empty.values()[LightType.SKY.ordinal()])
                        c.assertTrue(value == 15, "native upper-column semantics must restore effective sky15 everywhere");
                    c.assertTrue(empty.hasDisagreeingNativeSkyArray(world),
                            "fixture must expose a real retained native array that differs from the effective sky getter");
                    NbtCompound serialized = ChunkSerializer.serialize(world, chunk);
                    c.assertTrue(saved.equals(immutableInput), "restoring/removing the diamond must not rewrite the saved input");
                    empty.assertSerializedEqual(c, serialized);
                })));
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void genSparseLightSerialization(TestContext c) {
        if (skip(c, "genSparseLightSerialization", "single", "verify")) return;
        ServerWorld world = GenerationGameTest.world(c, GenerationGameTest.key("testgenlightserialization"));
        @SuppressWarnings("unchecked") CompletableFuture<RebaseEngine.Result>[] move = new CompletableFuture[1];
        run(c, List.of(
                once(() -> {
                    calm(world.getServer());
                    // Select an empty stratum before any chunk is requested. The fixture's geometry
                    // then consists solely of its own real floor/roof, with no generated terrain edits.
                    move[0] = engine(world).requestUnoccupied(world,
                            new FrameState(state(world).origin(), BigInteger.valueOf(488)));
                }),
                until(() -> move[0].isDone()),
                once(() -> {
                    c.assertTrue(move[0].join().ok(), "select empty light fixture: " + move[0].join().message());
                    GenerationGameTest.generated(world, CX, CZ);
                    for (int z = CZ - 1; z <= CZ + 1; z++) for (int x = CX - 1; x <= CX + 1; x++)
                        for (var section : world.getChunk(x, z).getSectionArray())
                            c.assertTrue(section.isEmpty(), "sparse light fixture requires genuinely empty source columns");
                    // Nonempty sections0 and7 allocate their native one-section halos1 and6.
                    // Middle AIR sections2..5 remain sparse; a single opening creates an XZ-varying
                    // upper-row fallback, rather than allowing a constant15 implementation to pass.
                    for (int z = (CZ - 1) * 16; z < (CZ + 2) * 16; z++)
                        for (int x = (CX - 1) * 16; x < (CX + 2) * 16; x++) {
                            set(world, new BlockPos(x, 0, z), Blocks.STONE.getDefaultState());
                            if (x != CX * 16 + 8 || z != CZ * 16 + 8)
                                set(world, new BlockPos(x, 112, z), Blocks.STONE.getDefaultState());
                        }
                    GenerationLightBarrier.awaitNeighborhood(world, CX, CZ);
                    var chunk = world.getChunk(CX, CZ);
                    var provider = world.getChunkManager().getLightingProvider();
                    var sectionPos = ChunkSectionPos.from(chunk.getPos(), MIDDLE_SECTION);
                    c.assertTrue(chunk.getSection(MIDDLE_SECTION - chunk.getBottomSectionCoord()).isEmpty(),
                            "the sparse/dense transition must leave actual AIR geometry unchanged");
                    c.assertTrue(provider.get(LightType.SKY).getLightSection(sectionPos) == null,
                            "fixture must begin with a genuinely absent native sky array");
                    LightField field = LightField.capture(world);
                    field.assertGradient(c, MIDDLE_SECTION);
                    BlockState[] geometry = geometry(chunk);
                    NbtCompound sparse = ChunkSerializer.serialize(world, chunk), sparseInput = sparse.copy();

                    // The public native readiness operation allocates SkyLightStorage.createSection's
                    // copy of the next upper bottom row. No nibble values or NBT are supplied by this test.
                    provider.setSectionStatus(sectionPos, false);
                    GenerationLightBarrier.awaitNeighborhood(world, CX, CZ);
                    c.assertTrue(provider.get(LightType.SKY).getLightSection(sectionPos) != null,
                            "fixture must acquire an actual native dense sky array");
                    field.assertEqual(c, world, "native sparse-to-dense allocation");
                    assertGeometry(c, chunk, geometry);
                    NbtCompound dense = ChunkSerializer.serialize(world, chunk), denseInput = dense.copy();

                    // Exercise both real FULL reader/load-task paths before the strict equality
                    // assertion. Only the light provider is unloaded; identical installed geometry
                    // remains available, as in the cached-FULL restoration regression.
                    restore(c, world, sparse, field, geometry);
                    restore(c, world, dense, field, geometry);
                    c.assertTrue(sparse.equals(sparseInput) && dense.equals(denseInput),
                            "native read/write must not mutate either saved input");
                    c.assertTrue(sparse.get("sections").equals(dense.get("sections")),
                            "actual ChunkSerializer encoded native sparse/dense allocation history despite identical effective light");
                })));
    }

    private static void restore(TestContext c, ServerWorld world, NbtCompound input, LightField field, BlockState[] geometry) {
        var provider = world.getChunkManager().getLightingProvider();
        unload(provider, new ChunkPos(CX, CZ));
        GenerationLightBarrier.awaitNeighborhood(world, CX, CZ);
        var decoded = ChunkSerializer.deserialize(world, world.getPointOfInterestStorage(), new ChunkPos(CX, CZ), input.copy());
        c.assertTrue(decoded instanceof WrapperProtoChunk && ((WrapperProtoChunk) decoded).getWrappedChunk().isLightOn(),
                "both records must follow the real already-lit FULL decoder path");
        GenerationLightBarrier.awaitNeighborhood(world, CX, CZ);
        assertUniformImport(c, provider, input, LightType.BLOCK, "BlockLight", 0);
        assertUniformImport(c, provider, input, LightType.SKY, "SkyLight", 15);
        assertUniformSave(c, world, provider);
        assertGeometry(c, decoded, geometry);
        Function<Chunk, CompletableFuture<Either<Chunk, ChunkHolder.Unloaded>>> converter =
                chunk -> CompletableFuture.completedFuture(Either.left(chunk));
        var templates = world.getServer().getStructureTemplateManager();
        var future = ChunkStatus.INITIALIZE_LIGHT.runLoadTask(world, templates, provider, converter, decoded)
                .thenCompose(result -> ChunkStatus.LIGHT.runLoadTask(world, templates, provider, converter, result.left().orElseThrow()));
        long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(30);
        world.getServer().runTasks(() -> {
            if (future.isDone()) return true;
            if (System.nanoTime() > deadline) throw new IllegalStateException("Native sparse light restoration timed out");
            provider.tick(); world.getChunkManager().executeQueuedTasks(); return future.isDone();
        });
        future.join();
        GenerationLightBarrier.awaitNeighborhood(world, CX, CZ);
        field.assertEqual(c, world, "native FULL round-trip");
        assertGeometry(c, world.getChunk(CX, CZ), geometry);
    }

    private static void assertUniformSave(TestContext c, ServerWorld world, ServerLightingProvider provider) {
        // A save can see queued imports before the native load task publishes them.
        // Expanding those live layers commits 2 KiB per section for the rest of their lifetime.
        var sky = provider.get(LightType.SKY);
        var uniform = new java.util.HashMap<Integer, ChunkNibbleArray>();
        for (int y = provider.getBottomY(); y < provider.getTopY(); y++) {
            var layer = sky.getLightSection(ChunkSectionPos.from(CX, y, CZ));
            if (layer != null && layer.isUninitialized(15)) uniform.put(y, layer);
        }
        c.assertTrue(!uniform.isEmpty(), "restore must exercise a queued full-sky layer");
        ChunkSerializer.serialize(world, world.getChunk(CX, CZ));
        // An unlit protochunk bypasses effective-sky canonicalization. Inspect the
        // raw output here so that a missing or misplaced native tag cannot hide.
        var proto = new ProtoChunk(new ChunkPos(CX, CZ), UpgradeData.NO_UPGRADE_DATA, world,
                world.getRegistryManager().get(RegistryKeys.BIOME), null);
        c.assertTrue(!proto.isLightOn(), "the raw save fixture must be unlit");
        var raw = ChunkSerializer.serialize(world, proto);
        c.assertTrue(!raw.contains("SkyLight") && !raw.contains("BlockLight"), "light belongs inside sections");
        var expected = new byte[ChunkNibbleArray.BYTES_LENGTH];
        java.util.Arrays.fill(expected, (byte)0xff);
        var remaining = new java.util.HashSet<>(uniform.keySet());
        for (var tag : raw.getList("sections", NbtElement.COMPOUND_TYPE)) {
            var section = (NbtCompound)tag;
            if (remaining.remove((int)section.getByte("Y")))
                c.assertTrue(java.util.Arrays.equals(expected, section.getByteArray("SkyLight")), "raw full-sky bytes must survive");
        }
        c.assertTrue(remaining.isEmpty(), "missing uniform sky section in raw save");
        for (var layer : uniform.values()) c.assertTrue(layer.isUninitialized(15),
                "saving must not expand a live uniform SKY layer into a writable byte array");
    }

    private static void assertUniformImport(TestContext c, ServerLightingProvider provider, NbtCompound input,
            LightType type, String key, int level) {
        var sections = input.getList("sections", NbtElement.COMPOUND_TYPE);
        var expected = new byte[net.minecraft.world.chunk.ChunkNibbleArray.BYTES_LENGTH];
        java.util.Arrays.fill(expected, (byte)(level | level << 4));
        for (int i = sections.size() - 1; i >= 0; i--) {
            var section = sections.getCompound(i);
            if (!java.util.Arrays.equals(expected, section.getByteArray(key))) continue;
            var pos = ChunkSectionPos.from(CX, section.getByte("Y"), CZ);
            var imported = provider.get(type).getLightSection(pos);
            c.assertTrue(imported != null && imported.isUninitialized(level),
                    "native deserialization must queue a uniform " + type + " layer at " + pos);
            return;
        }
        throw new IllegalStateException("Saved fixture has no uniform " + type + " layer at level " + level);
    }

    private static void set(ServerWorld world, BlockPos pos, BlockState state) {
        world.setBlockState(pos, state, Block.NOTIFY_LISTENERS | Block.FORCE_STATE);
    }

    private static BlockState[] geometry(Chunk chunk) {
        BlockState[] result = new BlockState[chunk.getHeight() * 256];
        var pos = new BlockPos.Mutable(); int i = 0;
        for (int y = chunk.getBottomY(); y < chunk.getTopY(); y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++)
            result[i++] = chunk.getBlockState(pos.set(CX * 16 + x, y, CZ * 16 + z));
        return result;
    }

    private static void assertGeometry(TestContext c, Chunk chunk, BlockState[] expected) {
        var pos = new BlockPos.Mutable(); int i = 0;
        for (int y = chunk.getBottomY(); y < chunk.getTopY(); y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++)
            c.assertTrue(chunk.getBlockState(pos.set(CX * 16 + x, y, CZ * 16 + z)) == expected[i++],
                    "light serialization/restoration changed geometry at " + pos);
    }

    private record LightField(int bottom, int top, byte[][] values) {
        static LightField capture(ServerWorld world) {
            var provider = world.getChunkManager().getLightingProvider();
            int bottom = provider.getBottomY() * 16, top = provider.getTopY() * 16;
            byte[][] values = new byte[LightType.values().length][(top - bottom) * 256];
            var pos = new BlockPos.Mutable();
            for (LightType type : LightType.values()) {
                int i = 0;
                for (int y = bottom; y < top; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++)
                    values[type.ordinal()][i++] = (byte)provider.get(type).getLightLevel(pos.set(CX * 16 + x, y, CZ * 16 + z));
            }
            return new LightField(bottom, top, values);
        }

        void assertEqual(TestContext c, ServerWorld world, String operation) {
            var provider = world.getChunkManager().getLightingProvider();
            var pos = new BlockPos.Mutable();
            for (LightType type : LightType.values()) {
                int i = 0;
                for (int y = bottom; y < top; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                    int expected = values[type.ordinal()][i++];
                    int actual = provider.get(type).getLightLevel(pos.set(CX * 16 + x, y, CZ * 16 + z));
                    c.assertTrue(actual == expected, operation + " changed effective " + type + " at " + pos + ": " + expected + "→" + actual);
                }
            }
        }

        void assertGradient(TestContext c, int section) {
            int min = 15, max = 0; boolean intermediate = false;
            for (int y = section * 16; y < section * 16 + 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                int value = values[LightType.SKY.ordinal()][(y - bottom) * 256 + z * 16 + x];
                min = Math.min(min, value); max = Math.max(max, value); intermediate |= value > 0 && value < 15;
            }
            c.assertTrue(min < max && intermediate, "native sparse sky fixture must contain an actual non15 XZ gradient: " + min + ".." + max);
        }

        boolean hasDisagreeingNativeSkyArray(ServerWorld world) {
            var view = world.getChunkManager().getLightingProvider().get(LightType.SKY);
            for (int section = bottom / 16; section < top / 16; section++) {
                var data = view.getLightSection(ChunkSectionPos.from(CX, section, CZ));
                if (data == null) continue;
                for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                    int expected = values[LightType.SKY.ordinal()][(section * 16 + y - bottom) * 256 + z * 16 + x];
                    if (data.get(x, y, z) != expected) return true;
                }
            }
            return false;
        }

        void assertSerializedEqual(TestContext c, NbtCompound nbt) {
            var sections = new java.util.HashMap<Integer, NbtCompound>();
            for (NbtElement element : nbt.getList("sections", NbtElement.COMPOUND_TYPE)) {
                NbtCompound section = (NbtCompound)element;
                c.assertTrue(sections.put((int)section.getByte("Y"), section) == null, "serializer duplicated a section");
            }
            for (int section = bottom / 16; section < top / 16; section++) {
                NbtCompound saved = sections.get(section);
                c.assertTrue(saved != null, "serializer omitted effective light section " + section);
                for (LightType type : LightType.values()) {
                    byte[] data = saved.getByteArray(type == LightType.SKY ? "SkyLight" : "BlockLight");
                    c.assertTrue(data.length == 2048, "serializer omitted effective " + type + " at section " + section);
                    for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                        int index = y * 256 + z * 16 + x;
                        int actual = data[index / 2] >> ((index & 1) * 4) & 15;
                        int expected = values[type.ordinal()][(section * 16 + y - bottom) * 256 + z * 16 + x];
                        c.assertTrue(actual == expected, "actual serializer disagrees with native effective " + type
                                + " at " + new BlockPos(CX * 16 + x, section * 16 + y, CZ * 16 + z)
                                + ": expected=" + expected + ", serialized=" + actual);
                    }
                }
            }
        }
    }

    private static void unload(ServerLightingProvider provider, ChunkPos pos) {
        try {
            var method = ServerLightingProvider.class.getDeclaredMethod("updateChunkStatus", ChunkPos.class);
            method.setAccessible(true); method.invoke(provider, pos);
        } catch (IllegalAccessException | NoSuchMethodException failure) { throw new IllegalStateException(failure); }
        catch (InvocationTargetException failure) { throw new IllegalStateException(failure.getCause()); }
    }
}
