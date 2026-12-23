package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import io.netty.buffer.Unpooled;
import java.util.Arrays;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.util.collection.PackedIntegerArray;
import net.minecraft.util.collection.PaletteStorage;
import net.minecraft.world.chunk.PalettedContainer;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class SectionWordStorageTest {
    private static final PalettedContainer.PaletteProvider PROVIDER = PalettedContainer.PaletteProvider.BLOCK_STATE;
    @BeforeAll static void bootstrap() { WorldgenSampling.registries(); }

    private static PaletteStorage storage(PalettedContainer<?> blocks) throws Exception {
        var field = Arrays.stream(PalettedContainer.class.getDeclaredFields())
                .filter(f -> f.getType() == PalettedContainer.Data.class).findFirst().orElseThrow();
        field.setAccessible(true);
        return ((PalettedContainer.Data<?>)field.get(blocks)).storage();
    }

    @Test void decodeRepetitiveSectionsWithoutRetainingFullWidthWords() throws Exception {
        var codec = PalettedContainer.createPalettedContainerCodec(Block.STATE_IDS, BlockState.CODEC, PROVIDER, Blocks.AIR.getDefaultState());
        var blocks = new PalettedContainer<>(Block.STATE_IDS, Blocks.AIR.getDefaultState(), PROVIDER);
        for (int z = 0; z < 16; z++) blocks.set(15, 1, z, Blocks.GLOWSTONE.getDefaultState());
        var nbt = codec.encodeStart(NbtOps.INSTANCE, blocks).result().orElseThrow();
        var decoded = codec.parse(NbtOps.INSTANCE, nbt).result().orElseThrow();
        var compact = assertInstanceOf(SectionWordStorage.class, storage(decoded));
        assertEquals(34, compact.retainedWords());
        assertEquals(nbt, codec.encodeStart(NbtOps.INSTANCE, decoded).result().orElseThrow());
        var expected = new PacketByteBuf(Unpooled.buffer());
        var actual = new PacketByteBuf(Unpooled.buffer());
        try {
            assertEquals(blocks.getPacketSize(), decoded.getPacketSize());
            blocks.writePacket(expected);
            decoded.writePacket(actual);
            assertEquals(expected, actual);
            assertEquals(34, compact.retainedWords(), "read-only packet output expanded the section");
            var other = new PalettedContainer<>(Block.STATE_IDS, Blocks.STONE.getDefaultState(), PROVIDER);
            other.set(0, 0, 0, Blocks.AIR.getDefaultState());
            actual.clear();
            other.writePacket(actual);
            decoded.readPacket(actual);
            assertEquals(0, actual.readableBytes());
            assertSame(Blocks.AIR.getDefaultState(), decoded.get(0, 0, 0));
            assertSame(Blocks.STONE.getDefaultState(), decoded.get(15, 1, 15));
            assertSame(Blocks.GLOWSTONE.getDefaultState(), blocks.get(15, 1, 15));
        } finally {
            actual.release();
            expected.release();
        }
    }

    @Test void exactWordsStayPrivateUntilFirstRealWrite() {
        for (int distinct : new int[]{1, 2, 15, 128, 222, 223, 224, 225, 256}) {
            long[] table = new long[distinct];
            // All keys start at the same hash slot, including indices above signed byte range.
            for (long x = 0, i = 0; i < distinct; x++) {
                if ((((x << 32) * 0x9e3779b97f4a7c15L) >>> 55) == 0) table[(int)i++] = (x << 32) | x;
            }
            long[] raw = new long[256];
            for (int i = 0; i < raw.length; i++) raw[i] = table[i % distinct];
            var nativeStorage = new PackedIntegerArray(4, 4096, raw);
            var packed = SectionWordStorage.compact(nativeStorage);
            if (distinct >= 224) {
                assertSame(nativeStorage, packed);
                continue;
            }
            var words = assertInstanceOf(SectionWordStorage.class, packed);
            var copy = assertInstanceOf(SectionWordStorage.class, words.copy());
            assertEquals(32 + distinct, words.retainedWords());
            assertArrayEquals(raw, words.packetWords());
            int[] ids = new int[4096], visited = new int[4096];
            words.writePaletteIndices(ids);
            int[] cursor = {0};
            words.forEach(id -> visited[cursor[0]++] = id);
            assertEquals(4096, cursor[0]);
            for (int i = 0; i < 4096; i++) {
                int expected = nativeStorage.get(i);
                assertEquals(expected, words.get(i));
                assertEquals(expected, ids[i]);
                assertEquals(expected, visited[i]);
            }
            assertThrows(IllegalArgumentException.class, () -> words.get(-1));
            assertThrows(IllegalArgumentException.class, () -> words.swap(4096, 0));
            assertThrows(IllegalArgumentException.class, () -> words.set(0, 16));
            assertThrows(IllegalArgumentException.class, () -> words.set(0, -1));
            int before = nativeStorage.get(4095);
            assertEquals(before, words.swap(4095, before));
            assertEquals(32 + distinct, words.retainedWords());
            assertEquals(before, words.swap(4095, before ^ 15));
            assertEquals(before ^ 15, words.get(4095));
            assertEquals(before, copy.get(4095));
            assertEquals(32 + distinct, copy.retainedWords());
            long[] writable = copy.getData();
            assertSame(writable, copy.getData());
            assertArrayEquals(raw, writable);
            var isolated = copy.copy();
            writable[0] ^= 15;
            assertEquals(15, copy.get(0));
            assertEquals(0, isolated.get(0));
            assertEquals(0, words.get(0));
            assertEquals(0, nativeStorage.get(0));
        }
    }

    @Test void doNotAdoptCustomStorageOrOtherWidthsAndLengths() {
        for (var storage : java.util.List.of(new PackedIntegerArray(4, 4096) {},
                new PackedIntegerArray(4, 64), new PackedIntegerArray(5, 4096))) {
            assertSame(storage, SectionWordStorage.compact(storage));
        }
    }

    @Test void independentCopyKeepsLightMasksCountsAndResizeListeners() throws Exception {
        var blocks = new PalettedContainer<>(Block.STATE_IDS, Blocks.AIR.getDefaultState(), PROVIDER);
        blocks.set(15, 15, 15, Blocks.GLOWSTONE.getDefaultState());
        var copy = ((GenerationPaletteAccess<BlockState>)blocks).unbound$independentCopy();
        var words = assertInstanceOf(SectionWordStorage.class, storage(copy));
        long[] rows = new long[256];
        assertTrue(BlockLightCandidates.emitters(copy, rows));
        assertEquals(1L << 60, rows[255]);
        assertEquals(1, Arrays.stream(rows).filter(row -> row != 0).count());
        var counts = new java.util.HashMap<BlockState, Integer>();
        assertTrue(((GenerationPaletteAccess<BlockState>)copy).unbound$countLocal(counts::put));
        assertEquals(4095, counts.get(Blocks.AIR.getDefaultState()));
        assertEquals(1, counts.get(Blocks.GLOWSTONE.getDefaultState()));
        assertEquals(34, words.retainedWords());
        var sibling = ((GenerationPaletteAccess<BlockState>)copy).unbound$independentCopy();
        var values = java.util.stream.StreamSupport.stream(Block.STATE_IDS.spliterator(), false).limit(300).toList();
        for (int i = 0; i < values.size(); i++) copy.set(i & 15, i >>> 8, (i >>> 4) & 15, values.get(i));
        for (int i = 0; i < values.size(); i++) {
            assertSame(values.get(i), copy.get(i & 15, i >>> 8, (i >>> 4) & 15));
            assertSame(Blocks.AIR.getDefaultState(), sibling.get(i & 15, i >>> 8, (i >>> 4) & 15));
        }
        assertSame(Blocks.GLOWSTONE.getDefaultState(), copy.get(15, 15, 15));
        assertEquals(34, ((SectionWordStorage)storage(sibling)).retainedWords());
    }

    @Test void concurrentRawAccessAlwaysReturnsTheSamePrivateArray() throws Exception {
        var words = SectionWordStorage.compact(new PackedIntegerArray(4, 4096));
        var copy = words.copy();
        var workers = java.util.concurrent.Executors.newFixedThreadPool(4);
        try {
            var start = new java.util.concurrent.CyclicBarrier(4);
            var futures = new java.util.ArrayList<java.util.concurrent.Future<long[]>>();
            for (int i = 0; i < 4; i++) futures.add(workers.submit(() -> {
                start.await(10, java.util.concurrent.TimeUnit.SECONDS);
                return words.getData();
            }));
            for (var future : futures) assertSame(future.get(10, java.util.concurrent.TimeUnit.SECONDS), words.getData());
            assertNotSame(words.getData(), copy.getData());
        } finally {
            workers.shutdownNow();
            assertTrue(workers.awaitTermination(10, java.util.concurrent.TimeUnit.SECONDS));
        }
    }
}
