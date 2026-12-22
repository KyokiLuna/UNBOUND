package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import io.netty.buffer.Unpooled;
import java.util.List;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.util.collection.EmptyPaletteStorage;
import net.minecraft.world.chunk.PalettedContainer;
import net.minecraft.world.chunk.PalettedContainer.PaletteProvider;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class PaletteMetadataTest {
    @BeforeAll static void bootstrap() { WorldgenSampling.registries(); }

    @Test void immutableMetadataIsSharedAndMutableIndicesArePrivate() {
        for (var provider : List.of(PaletteProvider.BLOCK_STATE, PaletteProvider.BIOME)) {
            for (int bits = 0; bits <= (provider == PaletteProvider.BLOCK_STATE ? 8 : 3); bits++) {
                var first = makeData(provider, bits);
                var second = makeData(provider, bits);
                assertSame(first.configuration(), second.configuration(), "bits=" + bits);
                assertEquals(provider.createDataProvider(Block.STATE_IDS, bits), first.configuration());
                assertNotSame(first.palette(), second.palette());
                var a = first.storage();
                var b = second.storage();
                assertEquals(provider.getContainerSize(), a.getSize());
                if (bits == 0) {
                    assertSame(a, b);
                    assertThrows(IllegalArgumentException.class, () -> a.set(0, 1));
                } else {
                    assertNotSame(a.getData(), b.getData());
                    a.set(0, 1);
                    assertEquals(0, b.get(0));
                }
            }
        }
    }

    private static PalettedContainer.Data<?> makeData(PaletteProvider provider, int bits) {
        return provider.createDataProvider(Block.STATE_IDS, bits).createData(Block.STATE_IDS,
                new PalettedContainer<>(Block.STATE_IDS, Blocks.AIR.getDefaultState(), provider),
                provider.getContainerSize());
    }

    @Test void networkReplacementAndGrowthKeepSeparateEntriesAndListeners() {
        var air = Blocks.AIR.getDefaultState();
        var stone = Blocks.STONE.getDefaultState();
        var target = new PalettedContainer<>(Block.STATE_IDS, air, PaletteProvider.BLOCK_STATE);
        var other = new PalettedContainer<>(Block.STATE_IDS, air, PaletteProvider.BLOCK_STATE);
        var sender = new PalettedContainer<>(Block.STATE_IDS, stone, PaletteProvider.BLOCK_STATE);
        var buf = new PacketByteBuf(Unpooled.buffer());
        try {
            sender.writePacket(buf);
            target.readPacket(buf);
            assertEquals(0, buf.readableBytes());
            assertSame(stone, target.get(0, 0, 0));
            assertSame(air, other.get(0, 0, 0));
            var lamp = Blocks.GLOWSTONE.getDefaultState();
            target.swap(0, 0, 0, lamp);
            assertSame(lamp, target.get(0, 0, 0));
            assertSame(stone, target.get(1, 0, 0));
            assertSame(stone, sender.get(0, 0, 0));
            assertSame(air, other.get(0, 0, 0));
            target.writePacket(buf);
            other.readPacket(buf);
            target.swap(0, 0, 0, air);
            assertSame(lamp, other.get(0, 0, 0));
            assertEquals(0, buf.readableBytes());
        } finally { buf.release(); }
    }

    @Test void preserveCustomAndNonstandardStorage() throws ReflectiveOperationException {
        var config = PaletteProvider.BLOCK_STATE.createDataProvider(Block.STATE_IDS, 0);
        var field = java.util.Arrays.stream(PalettedContainer.class.getDeclaredFields())
                .filter(f -> f.getType() == PalettedContainer.Data.class).findFirst().orElseThrow();
        field.setAccessible(true);
        for (var storage : List.of(new EmptyPaletteStorage(63), new EmptyPaletteStorage(4096) {})) {
            var owner = new PalettedContainer<>(Block.STATE_IDS, PaletteProvider.BLOCK_STATE,
                    config, storage, List.of(Blocks.AIR.getDefaultState()));
            var data = (PalettedContainer.Data<?>) field.get(owner);
            assertSame(storage, data.storage());
        }
    }
}
