package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.serialization.Lifecycle;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;
import net.minecraft.block.Blocks;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.SimpleRegistry;
import net.minecraft.structure.StructureStart;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.chunk.UpgradeData;
import net.minecraft.world.gen.StructureAccessor;
import net.minecraft.world.gen.chunk.Blender;
import net.minecraft.world.gen.chunk.ChunkNoiseSampler;
import net.minecraft.world.gen.structure.Structure;
import org.junit.jupiter.api.Test;

class GenerationBiomeHandoffTest {
    @Test void inlineCarversOwnerRetainsTheNativeBiomeSamplerWithoutMutatingItsPublishedView() {
        var sampling = new WorldgenSampling(0x48414e444f4646L);
        var biomes = biomes(sampling);
        var work = new GenerationStageWork();
        var original = new AtomicReference<ProtoChunk>();
        var nativeSampler = new AtomicReference<ChunkNoiseSampler>();
        var structures = new StructureAccessor(null, null, null) {
            @Override public List<StructureStart> getStructureStarts(ChunkPos pos, Predicate<Structure> predicate) {
                return List.of();
            }
        };
        var published = work.get(GenerationStageWork.Stage.CARVERS, 17, () -> GenerationRawSource.isolated(() -> {
            var handoff = new GenerationRawSource.BiomeHandoff();
            var view = work.get(GenerationStageWork.Stage.BIOMES, 17, () -> {
                var chunk = chunk(biomes);
                sampling.vanilla.populateBiomes(Runnable::run, sampling.vanillaNoise, Blender.getNoBlending(), structures, chunk).join();
                chunk.setStatus(ChunkStatus.BIOMES);
                original.set(chunk);
                nativeSampler.set(chunk.getOrCreateChunkNoiseSampler(ignored -> { throw new AssertionError("Native BIOMES already created its sampler"); }));
                var immutable = new GenerationRawSource.BiomeSnapshot(chunk);
                handoff.offer(chunk);
                return immutable;
            });
            var claimed = handoff.take();
            assertSame(original.get(), claimed, "only the inline owner carries its native stage object forward");
            assertNull(handoff.take(), "the transfer retains no mutable chunk after it is claimed");
            var before = chunk(biomes);
            view.projectTo(before, 0, biomes);
            sampling.vanilla.populateNoise(Runnable::run, Blender.getNoBlending(), sampling.vanillaNoise, structures, claimed).join();
            assertSame(nativeSampler.get(), claimed.getOrCreateChunkNoiseSampler(ignored -> { throw new AssertionError("Native NOISE must reuse the BIOMES sampler"); }));
            claimed.setStatus(ChunkStatus.NOISE);
            claimed.setBlockState(claimed.getPos().getBlockPos(1, 70, 1), Blocks.DIAMOND_BLOCK.getDefaultState(), false);
            claimed.populateBiomes((x, y, z, ignored) -> biomes.entryOf(BiomeKeys.THE_VOID), null);
            var after = chunk(biomes);
            view.projectTo(after, 0, biomes);
            for (int section = 0; section < before.getSectionArray().length; section++) {
                assertTrue(after.getSection(section).isEmpty(), "publishing BIOMES never publishes the owner's later terrain");
                for (int y = 0; y < 4; y++) for (int z = 0; z < 4; z++) for (int x = 0; x < 4; x++)
                    assertEquals(before.getSection(section).getBiome(x, y, z), after.getSection(section).getBiome(x, y, z));
            }
            return view;
        }));
        assertNotNull(published);
        assertEquals(0, work.inFlightCount());
    }

    @Test void handoffIsSingleUseAndRejectsAnotherStageWorkersMutableAccess() throws Exception {
        var sampling = new WorldgenSampling(19);
        var source = chunk(biomes(sampling));
        var handoff = new GenerationRawSource.BiomeHandoff();
        assertThrows(IllegalArgumentException.class, () -> handoff.offer(source));
        source.setStatus(ChunkStatus.BIOMES);
        handoff.offer(source);
        CompletableFuture.runAsync(() -> {
            assertThrows(IllegalStateException.class, handoff::take);
            assertThrows(IllegalStateException.class, () -> handoff.offer(source));
        }).get(5, TimeUnit.SECONDS);
        assertSame(source, handoff.take(), "a rejected worker cannot consume the owning stage's transfer");
        assertNull(handoff.take());
        assertThrows(IllegalStateException.class, () -> handoff.offer(source));
        var cacheHit = new GenerationRawSource.BiomeHandoff();
        assertNull(cacheHit.take(), "a cache hit or another BIOMES owner supplies no mutable stage object");
        assertThrows(IllegalStateException.class, () -> cacheHit.offer(source));
    }

    private static Registry<Biome> biomes(WorldgenSampling sampling) {
        var result = new SimpleRegistry<Biome>(RegistryKeys.BIOME, Lifecycle.stable());
        sampling.lookup.getWrapperOrThrow(RegistryKeys.BIOME).streamEntries()
                .forEach(entry -> Registry.register(result, entry.registryKey(), entry.value()));
        return result;
    }

    private static ProtoChunk chunk(Registry<Biome> biomes) {
        return new ProtoChunk(new ChunkPos(-3, 2), UpgradeData.NO_UPGRADE_DATA, WorldgenSampling.HEIGHT, biomes, null);
    }
}
