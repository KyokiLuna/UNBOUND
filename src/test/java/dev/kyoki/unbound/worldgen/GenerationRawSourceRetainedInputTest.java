package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.serialization.Lifecycle;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.block.Blocks;
import net.minecraft.registry.DynamicRegistryManager;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.SimpleRegistry;
import net.minecraft.structure.StructureContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.HeightLimitView;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.chunk.UpgradeData;
import org.junit.jupiter.api.Test;

class GenerationRawSourceRetainedInputTest {
    @Test void evictedRawInputReusesPristineRecipeCenterWithoutRegeneratingOrHoldingRawMonitor() {
        var original = source(0);
        var other = source(1);
        var raw = new GenerationPayloadCache<Long, GenerationChunkSnapshot>(1, 1L << 20, GenerationChunkSnapshot::retainedBytes);
        raw.put(0L, original); raw.put(ChunkPos.toLong(1, 0), other);
        assertNull(raw.get(0L), "the ordinary raw cache has really evicted the center");
        var lookups = new AtomicInteger();
        var recovered = GenerationRawSource.cachedInput(raw, 0L, key -> {
            assertFalse(Thread.holdsLock(raw), "the source monitor must be released before consulting recipe ownership");
            lookups.incrementAndGet();
            return key == 0L ? original : null;
        });
        assertSame(original, recovered);
        var firstOwner = recovered.featureView();
        firstOwner.setBlockState(new BlockPos(2, 4, 3), Blocks.DIAMOND_BLOCK.getDefaultState(), false);
        assertTrue(recovered.instantiate().getBlockState(new BlockPos(2, 4, 3)).isOf(Blocks.STONE),
                "feature recipients cannot change the retained pre-feature terrain");
        assertSame(other, raw.get(ChunkPos.toLong(1, 0)), "reuse does not promote duplicate retention or evict another raw input");
        assertEquals(1, lookups.get());
    }

    @Test void hotInputsSkipRecipeLookupAndMissingOrForeignCentersAreNeverInvented() {
        var raw = new GenerationPayloadCache<Long, GenerationChunkSnapshot>(1, 1L << 20, GenerationChunkSnapshot::retainedBytes);
        var original = source(0); raw.put(0L, original);
        assertSame(original, GenerationRawSource.cachedInput(raw, 0L, key -> { throw new AssertionError("hot input queried recipe"); }));
        long absent = ChunkPos.toLong(3, 0);
        assertNull(GenerationRawSource.cachedInput(raw, absent, key -> null));
        assertThrows(IllegalArgumentException.class, () -> GenerationRawSource.cachedInput(raw, absent, key -> original));
    }

    private static GenerationChunkSnapshot source(int x) {
        var lookup = WorldgenSampling.registries().getWrapperOrThrow(RegistryKeys.BIOME);
        var biomes = new SimpleRegistry<Biome>(RegistryKeys.BIOME, Lifecycle.stable());
        Registry.register(biomes, BiomeKeys.PLAINS, lookup.getOrThrow(BiomeKeys.PLAINS).value());
        var chunk = new ProtoChunk(new ChunkPos(x, 0), UpgradeData.NO_UPGRADE_DATA, HeightLimitView.create(0, 16), biomes, null);
        chunk.setStatus(ChunkStatus.CARVERS);
        chunk.setBlockState(chunk.getPos().getBlockPos(2, 4, 3), Blocks.STONE.getDefaultState(), false);
        return GenerationChunkSnapshot.capture(chunk, biomes, new StructureContext(null, DynamicRegistryManager.EMPTY, null));
    }
}
