package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.Lifecycle;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtOps;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.SimpleRegistry;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.world.chunk.PalettedContainer;
import org.junit.jupiter.api.Test;

class SectionPaletteNbtTest {
    private static final PalettedContainer.PaletteProvider BLOCKS = PalettedContainer.PaletteProvider.BLOCK_STATE;
    private static final PalettedContainer.PaletteProvider BIOMES = PalettedContainer.PaletteProvider.BIOME;
    private int calls;

    @SuppressWarnings("unchecked")
    private final Operation<DataResult<NbtElement>> nativeEncoder = args -> {
        calls++;
        return ((Codec<Object>)args[0]).encodeStart(NbtOps.INSTANCE, args[2]);
    };

    private static Codec<PalettedContainer<BlockState>> blocks() {
        WorldgenSampling.registries();
        return PalettedContainer.createPalettedContainerCodec(Block.STATE_IDS, BlockState.CODEC, BLOCKS, Blocks.AIR.getDefaultState());
    }

    private NbtCompound save(SectionPaletteNbt cache, Codec<?> codec, Object value) {
        return (NbtCompound)cache.encode(codec, NbtOps.INSTANCE, value, nativeEncoder).result().orElseThrow();
    }

    private static byte[] bytes(NbtCompound tag) throws IOException {
        var out = new ByteArrayOutputStream();
        NbtIo.write(tag, new DataOutputStream(out));
        return out.toByteArray();
    }

    @Test void sameValuesHaveIndependentNativePayloadsIncludingProperties() throws IOException {
        var codec = blocks();
        var cache = new SectionPaletteNbt();
        for (var block : new Block[]{Blocks.AIR, Blocks.END_STONE, Blocks.OAK_STAIRS, Blocks.WATER}) {
            var section = new PalettedContainer<>(Block.STATE_IDS, block.getDefaultState(), BLOCKS);
            var expected = (NbtCompound)codec.encodeStart(NbtOps.INSTANCE, section).result().orElseThrow();
            int before = calls;
            var first = save(cache, codec, section);
            assertArrayEquals(bytes(expected), bytes(first));
            first.getList("palette", NbtElement.COMPOUND_TYPE).getCompound(0).putString("Name", "corrupt");
            var second = save(cache, codec, section.slice());
            assertArrayEquals(bytes(expected), bytes(second));
            second.getList("palette", NbtElement.COMPOUND_TYPE).clear();
            assertArrayEquals(bytes(expected), bytes(save(cache, codec, section)));
            assertEquals(before + 1, calls, "one native encoding per repeated singular value");
        }
    }

    @Test void registryEntriesUseTheirOwnCodecAndNeverSurviveAnotherSave() throws IOException {
        var lookup = WorldgenSampling.registries().getWrapperOrThrow(RegistryKeys.BIOME);
        var registry = new SimpleRegistry<>(RegistryKeys.BIOME, Lifecycle.stable());
        lookup.streamEntries().forEach(e -> Registry.register(registry, e.registryKey(), e.value()));
        var ids = registry.getIndexedEntries();
        var plains = registry.entryOf(BiomeKeys.PLAINS);
        var codec = PalettedContainer.createReadableContainerCodec(ids, registry.createEntryCodec(), BIOMES, plains);
        var other = PalettedContainer.createReadableContainerCodec(ids, registry.createEntryCodec(), BIOMES, plains);
        var cache = new SectionPaletteNbt();
        for (var key : java.util.List.of(BiomeKeys.THE_END, BiomeKeys.PLAINS)) {
            var section = new PalettedContainer<>(ids, registry.entryOf(key), BIOMES);
            var expected = (NbtCompound)codec.encodeStart(NbtOps.INSTANCE, section).result().orElseThrow();
            var first = save(cache, codec, section);
            first.remove("palette");
            assertArrayEquals(bytes(expected), bytes(save(cache, codec, section.slice())));
            assertArrayEquals(bytes(expected), bytes(save(cache, other, section)));
            assertArrayEquals(bytes(expected), bytes(save(new SectionPaletteNbt(), codec, section)));
        }
        assertEquals(6, calls);
    }

    @Test void mixedEditedAndCustomContainersRetainTheirSerializer() {
        var codec = blocks();
        var cache = new SectionPaletteNbt();
        var section = new PalettedContainer<>(Block.STATE_IDS, Blocks.AIR.getDefaultState(), BLOCKS);
        save(cache, codec, section);
        var custom = new PalettedContainer<>(Block.STATE_IDS, Blocks.AIR.getDefaultState(), BLOCKS) { };
        save(cache, codec, custom);
        section.swapUnsafe(1, 2, 3, Blocks.DIAMOND_BLOCK.getDefaultState());
        for (int n = 0; n < 2; n++) {
            var tag = save(cache, codec, section);
            assertTrue(tag.contains("data"));
            assertEquals(Blocks.DIAMOND_BLOCK.getDefaultState(), codec.parse(NbtOps.INSTANCE, tag).result().orElseThrow().get(1, 2, 3));
        }
        assertEquals(4, calls);
    }

    @Test void failuresAreNeverReused() {
        var codec = blocks();
        var section = new PalettedContainer<>(Block.STATE_IDS, Blocks.AIR.getDefaultState(), BLOCKS);
        var cache = new SectionPaletteNbt();
        assertTrue(cache.encode(codec, NbtOps.INSTANCE, section, args -> DataResult.error(() -> "failed")).error().isPresent());
        var foreign = new NbtCompound();
        foreign.putInt("extension", 42);
        assertSame(foreign, cache.encode(codec, NbtOps.INSTANCE, section, args -> DataResult.success(foreign)).result().orElseThrow());
        save(cache, codec, section);
        assertEquals(1, calls);
    }

    @Test void mutationDuringEncodingCannotAssociateTheNewStateWithTheOldKey() {
        var codec = blocks();
        var section = new PalettedContainer<>(Block.STATE_IDS, Blocks.AIR.getDefaultState(), BLOCKS);
        var cache = new SectionPaletteNbt();
        var expected = codec.encodeStart(NbtOps.INSTANCE, section).result().orElseThrow();
        var first = cache.encode(codec, NbtOps.INSTANCE, section, args -> {
            section.swap(1, 2, 3, Blocks.EMERALD_BLOCK.getDefaultState());
            return nativeEncoder.call(args);
        });
        assertEquals(expected, first.result().orElseThrow());
        assertEquals(expected, save(cache, codec, new PalettedContainer<>(Block.STATE_IDS, Blocks.AIR.getDefaultState(), BLOCKS)));
        assertEquals(codec.encodeStart(NbtOps.INSTANCE, section).result().orElseThrow(), save(cache, codec, section));
    }

    @Test void uniformSectionBatchCutsAllocationAgainstTheSameCodec() {
        var codec = blocks();
        var bean = assertInstanceOf(com.sun.management.ThreadMXBean.class, ManagementFactory.getThreadMXBean());
        assertTrue(bean.isThreadAllocatedMemoryEnabled());
        var air = new PalettedContainer<>(Block.STATE_IDS, Blocks.AIR.getDefaultState(), BLOCKS);
        long id = Thread.currentThread().getId();
        long[] bytes = new long[2];
        int sum = 0;
        for (int run = 0; run < 4; run++) {
            long start = bean.getThreadAllocatedBytes(id);
            for (int chunk = 0; chunk < 64; chunk++) {
                var cache = new SectionPaletteNbt();
                for (int y = 0; y < 24; y++) {
                    NbtElement result = run % 2 == 0 ? codec.encodeStart(NbtOps.INSTANCE, air).result().orElseThrow()
                            : save(cache, codec, air);
                    sum += ((NbtCompound)result).getSize();
                }
            }
            bytes[run % 2] = bean.getThreadAllocatedBytes(id) - start;
        }
        assertEquals(4 * 64 * 24, sum);
        System.out.println("Uniform air batch bytes native=" + bytes[0] + " candidate=" + bytes[1]);
        assertTrue(bytes[1] < bytes[0] / 2);
    }
}
