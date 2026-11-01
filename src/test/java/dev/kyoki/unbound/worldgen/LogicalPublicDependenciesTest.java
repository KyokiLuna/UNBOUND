package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.datafixers.util.Either;
import com.mojang.serialization.Lifecycle;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtOps;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.SimpleRegistry;
import net.minecraft.server.world.ChunkHolder;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.HeightLimitView;
import net.minecraft.world.StructureWorldAccess;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.chunk.BelowZeroRetrogen;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.chunk.UpgradeData;
import net.minecraft.world.gen.chunk.BlendingData;
import net.minecraft.world.gen.chunk.NoiseChunkGenerator;
import org.junit.jupiter.api.Test;

class LogicalPublicDependenciesTest {
    private static final HeightLimitView PAGED = HeightLimitView.create(-768, 1536);

    @Test void incompletePreviousFutureMustAuthorizeProjectionBeforeAnyPublicHaloIsRequested() {
        var sampling = new WorldgenSampling(31);
        var context = sampling.logical.context(dev.kyoki.unbound.frame.FrameState.zero(WorldgenSampling.SPACE));
        var target = chunk(PAGED); target.setStatus(ChunkStatus.STRUCTURE_STARTS);
        var previous = new CompletableFuture<Either<Chunk, ChunkHolder.Unloaded>>();
        var queued = new ArrayList<Runnable>(); var haloRequests = new AtomicInteger();
        var result = LogicalPublicDependencies.afterCenter(previous,
                center -> sampling.logical.projectedBiomes(context, center), () -> {
                    haloRequests.incrementAndGet(); throw new AssertionError("fresh projection must not request the unused public halo");
                }, queued::add);
        assertFalse(result.isDone()); assertTrue(queued.isEmpty()); assertEquals(0, haloRequests.get());
        previous.complete(Either.left(target));
        assertFalse(result.isDone()); assertEquals(1, queued.size());
        queued.remove(0).run();
        assertEquals(List.of(target), result.join().left().orElseThrow());
        assertEquals(0, haloRequests.get());
        assertEquals(ChunkStatus.STRUCTURE_STARTS, target.getStatus(), "admission never fabricates a completed native stage");
    }

    @Test void nativeBandLegacyMetadataAndUnloadedPreviousStatesRetainNativeFallbackAndFailures() {
        var sampling = new WorldgenSampling(31);
        var context = sampling.logical.context(dev.kyoki.unbound.frame.FrameState.zero(WorldgenSampling.SPACE));
        var nativeBand = chunk(sampling.logical.generationBand());
        var blended = chunk(PAGED);
        var blend = new NbtCompound(); blend.putInt("min_section", 0); blend.putInt("max_section", 16);
        blended.setBlendingData(BlendingData.CODEC.parse(NbtOps.INSTANCE, blend).result().orElseThrow());
        var retro = chunk(PAGED); var old = new NbtCompound(); old.putString("target_status", "minecraft:full");
        retro.setBelowZeroRetrogen(BelowZeroRetrogen.fromNbt(old)); assertTrue(retro.hasBelowZeroRetrogen());
        for (var center : List.of(nativeBand, blended, retro)) {
            var nativeFuture = new CompletableFuture<Either<List<Chunk>, ChunkHolder.Unloaded>>();
            var calls = new AtomicInteger();
            var result = LogicalPublicDependencies.afterCenter(CompletableFuture.completedFuture(Either.left(center)),
                    actual -> sampling.logical.projectedBiomes(context, actual), () -> { calls.incrementAndGet(); return nativeFuture; }, Runnable::run);
            assertEquals(1, calls.get()); assertFalse(result.isDone());
            var nativeRegion = List.<Chunk>of(center, center, center);
            nativeFuture.complete(Either.left(nativeRegion)); assertSame(nativeRegion, result.join().left().orElseThrow());
        }
        var unloaded = new ChunkHolder.Unloaded() { };
        var missing = LogicalPublicDependencies.afterCenter(CompletableFuture.completedFuture(Either.right(unloaded)),
                center -> { fail("unloaded previous state has no geometry predicate"); return false; },
                () -> { fail("unloaded previous state must not start native generation"); return null; }, Runnable::run);
        assertSame(unloaded, missing.join().right().orElseThrow());
        var failure = new IllegalStateException("native predecessor failed");
        var failed = LogicalPublicDependencies.afterCenter(CompletableFuture.failedFuture(failure), center -> true,
                () -> { fail("failed storage must not become fresh generation"); return null; }, Runnable::run);
        assertSame(failure, assertThrows(CompletionException.class, failed::join).getCause());
    }

    @Test void nativeLightAndPrivateStageMarginsRemainUnchangedAndOnlyFreshCarvingSkipsItsScan() {
        var sampling = new WorldgenSampling(31);
        var eligible = Set.of(ChunkStatus.STRUCTURE_REFERENCES, ChunkStatus.BIOMES, ChunkStatus.NOISE,
                ChunkStatus.SURFACE, ChunkStatus.CARVERS, ChunkStatus.FEATURES);
        for (ChunkStatus status : ChunkStatus.createOrderedList()) {
            assertEquals(eligible.contains(status), LogicalPublicDependencies.eligible(status));
            if (eligible.contains(status)) assertEquals(8, status.getTaskMargin(), "global native status margins are never modified");
        }
        assertFalse(LogicalPublicDependencies.eligible(ChunkStatus.LIGHT)); assertEquals(1, ChunkStatus.LIGHT.getTaskMargin());
        var context = sampling.logical.context(dev.kyoki.unbound.frame.FrameState.zero(WorldgenSampling.SPACE));
        var projected = chunk(PAGED); var nativeBand = chunk(sampling.logical.generationBand());
        var reads = new AtomicInteger();
        var region = (StructureWorldAccess)Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{StructureWorldAccess.class},
                (proxy, method, args) -> {
                    if (method.getName().equals("getChunk")) { reads.incrementAndGet(); return nativeBand; }
                    throw new AssertionError("Unexpected native carving dependency " + method);
                });
        context.run(() -> LogicalBlending.carvingMasks(region, sampling.logical, projected)); assertEquals(0, reads.get());
        context.run(() -> LogicalBlending.carvingMasks(region, new NoiseChunkGenerator(sampling.biomes, sampling.settings), projected)); assertEquals(8, reads.get());
        context.run(() -> LogicalBlending.carvingMasks(region, sampling.logical, nativeBand)); assertEquals(16, reads.get());
        context.run(() -> GenerationRawSource.isolated(() -> {
            LogicalBlending.carvingMasks(region, sampling.logical, projected); return null;
        }));
        assertEquals(24, reads.get(), "private CARVERS still reads its complete actual native geometry neighborhood");
    }

    private static ProtoChunk chunk(HeightLimitView height) {
        var biomes = new SimpleRegistry<Biome>(RegistryKeys.BIOME, Lifecycle.stable());
        WorldgenSampling.registries().getWrapperOrThrow(RegistryKeys.BIOME).streamEntries()
                .forEach(entry -> Registry.register(biomes, entry.registryKey(), entry.value()));
        return new ProtoChunk(new ChunkPos(13, -17), UpgradeData.NO_UPGRADE_DATA, height, biomes, null);
    }
}
