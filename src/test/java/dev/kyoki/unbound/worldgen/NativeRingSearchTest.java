package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.atomic.AtomicInteger;
import com.mojang.serialization.Lifecycle;
import java.util.Map;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.SimpleRegistry;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.registry.entry.RegistryEntryList;
import net.minecraft.structure.StructureSet;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.world.gen.GenerationStep;
import net.minecraft.world.gen.StructureTerrainAdaptation;
import net.minecraft.world.gen.structure.StrongholdStructure;
import net.minecraft.world.gen.structure.Structure;
import net.minecraft.structure.StructureSetKeys;
import net.minecraft.world.gen.chunk.placement.ConcentricRingsStructurePlacement;
import org.junit.jupiter.api.Test;

class NativeRingSearchTest {
    @Test void vanillaSearchAndLogicalCalculatorExposeIdenticalOrderedPositions() {
        var world = new WorldgenSampling(12345L);
        // BuiltinRegistries has no loaded datapack biome tags. Use an explicit
        // preferred list here. The server GameTest exercises the installed tags.
        var preferred = RegistryEntryList.of(world.lookup.getWrapperOrThrow(RegistryKeys.BIOME).getOrThrow(BiomeKeys.PLAINS));
        var ring = new ConcentricRingsStructurePlacement(32, 3, 128, preferred);
        RegistryEntry<Structure> entry = RegistryEntry.of(new StrongholdStructure(new Structure.Config(
                preferred, Map.of(), GenerationStep.Feature.STRONGHOLDS, StructureTerrainAdaptation.NONE)));
        var registry = new SimpleRegistry<>(RegistryKeys.STRUCTURE_SET, Lifecycle.stable());
        registry.add(StructureSetKeys.STRONGHOLDS, new StructureSet(entry, ring), Lifecycle.stable());
        registry.freeze();
        var structures = registry.getReadOnlyWrapper();
        var nativeCalculator = world.vanilla.createStructurePlacementCalculator(structures, world.vanillaNoise, world.seed);
        var logical = world.logical.createStructurePlacementCalculator(structures, world.vanillaNoise, world.seed);
        var demand = (NativeRingSearch.Access) logical;
        logical.tryCalculate();
        nativeCalculator.tryCalculate();
        assertTrue(logical.getPlacements(entry).contains(ring));
        assertEquals(nativeCalculator.getPlacements(entry), logical.getPlacements(entry));
        assertTrue(demand.unbound$pendingRing(ring));
        assertFalse(((NativeRingSearch.Access) nativeCalculator).unbound$pendingRing(ring));
        var expected = nativeCalculator.getPlacementPositions(ring);
        assertEquals(128, expected.size());
        var found = logical.getPlacementPositions(ring);
        assertEquals(expected, found);
        assertFalse(demand.unbound$pendingRing(ring));
        assertSame(found, logical.getPlacementPositions(ring));
    }

    @Test void onlyFirstDemandSchedulesTheRequestedPlacementInItsOwnCalculator() {
        var a = new NativeRingSearch<String>();
        var b = new NativeRingSearch<String>();
        var calls = new AtomicInteger();
        var source = new CompletableFuture<String>();
        var pending = a.defer("one", () -> { calls.incrementAndGet(); return source; });
        var second = a.defer("two", () -> CompletableFuture.completedFuture(calls.incrementAndGet()));
        var other = b.defer("one", () -> CompletableFuture.completedFuture(calls.incrementAndGet()));
        a.request("absent");
        assertEquals(0, calls.get());
        assertTrue(a.pending("one"));
        a.request("one");
        a.request("one");
        assertFalse(a.pending("one"));
        assertEquals(1, calls.get());
        assertFalse(pending.isDone());
        assertFalse(second.isDone());
        assertFalse(other.isDone());
        source.complete("native");
        assertEquals("native", pending.join());
        a.request("two");
        assertEquals(2, second.join());
        b.request("one");
        assertEquals(3, other.join());
    }

    @Test void schedulingAndWorkerFailuresReachTheReaderWithoutRetry() {
        for (boolean worker : new boolean[]{false, true}) {
            var search = new NativeRingSearch<String>();
            var failure = new IllegalStateException("failed search");
            var calls = new AtomicInteger();
            CompletableFuture<String> future = search.defer("ring", () -> {
                calls.incrementAndGet();
                if (worker) return CompletableFuture.failedFuture(failure);
                throw failure;
            });
            for (int i = 0; i < 2; i++) {
                search.request("ring");
                assertSame(failure, assertThrows(CompletionException.class, future::join).getCause());
            }
            assertEquals(1, calls.get());
        }
    }
}
