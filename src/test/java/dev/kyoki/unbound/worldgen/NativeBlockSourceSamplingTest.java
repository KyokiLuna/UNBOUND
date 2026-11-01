package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import com.google.common.collect.ImmutableList;
import java.util.AbstractList;
import java.util.ArrayList;
import java.util.ConcurrentModificationException;
import java.util.Iterator;
import java.util.List;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.util.math.random.CheckedRandom;
import net.minecraft.world.gen.ChainedBlockSource;
import net.minecraft.world.gen.chunk.ChunkNoiseSampler;
import net.minecraft.world.gen.densityfunction.DensityFunction;
import org.junit.jupiter.api.Test;

class NativeBlockSourceSamplingTest {
    static { WorldgenSampling.registries(); }

    @Test void actualNativeImmutableChainsKeepShortCircuitOrderAndRandomConsumption() {
        for (int seed : new int[]{0, 1, -37, 731}) for (boolean firstWins : new boolean[]{false, true}) {
            var expected = randomChain(seed, firstWins); var actual = randomChain(seed, firstWins);
            var position = new DensityFunction.UnblendedNoisePos(-17, -63, 31);
            assertSame(expected.source().sample(position), NativeBlockSourceSampling.sample(actual.source(), position));
            assertEquals(expected.calls(), actual.calls());
            assertEquals(firstWins ? List.of("first") : List.of("first", "second"), actual.calls());
            assertEquals(expected.random().nextLong(), actual.random().nextLong(), "traversal never consumes or skips native RNG calls");
        }
    }

    @Test void emptySingletonAndAllNullListsKeepNativeResults() {
        var position = new DensityFunction.UnblendedNoisePos(0, 0, 0);
        for (var list : List.of(ImmutableList.<ChunkNoiseSampler.BlockStateSampler>of(),
                ImmutableList.<ChunkNoiseSampler.BlockStateSampler>of(p -> null),
                ImmutableList.<ChunkNoiseSampler.BlockStateSampler>of(p -> Blocks.AIR.getDefaultState()),
                ImmutableList.<ChunkNoiseSampler.BlockStateSampler>of(p -> null, p -> null))) {
            var source = new ChainedBlockSource(list);
            assertSame(source.sample(position), NativeBlockSourceSampling.sample(source, position));
        }
        var nullPosition = new ChainedBlockSource(ImmutableList.of(p -> { assertNull(p); return Blocks.AIR.getDefaultState(); }));
        assertSame(nullPosition.sample(null), NativeBlockSourceSampling.sample(nullPosition, null));
    }

    @Test void callbacksReceiveTheSameMutablePositionAndExceptionsAreNotWrapped() {
        var position = new MutablePosition(); var calls = new ArrayList<String>();
        ChunkNoiseSampler.BlockStateSampler first = p -> { assertSame(position, p); position.y++; calls.add("first"); return null; };
        ChunkNoiseSampler.BlockStateSampler second = p -> { assertSame(position, p); assertEquals(1, p.blockY()); calls.add("second"); return Blocks.GOLD_BLOCK.getDefaultState(); };
        assertSame(Blocks.GOLD_BLOCK.getDefaultState(), NativeBlockSourceSampling.sample(new ChainedBlockSource(ImmutableList.of(first, second)), position));
        assertEquals(List.of("first", "second"), calls);
        var failure = new IllegalStateException("native callback failure");
        var throwing = new ChainedBlockSource(ImmutableList.of(p -> { throw failure; }, p -> { fail("short-circuited"); return null; }));
        assertSame(failure, assertThrows(IllegalStateException.class, () -> NativeBlockSourceSampling.sample(throwing, position)));
        assertSame(failure, assertThrows(IllegalStateException.class, () -> throwing.sample(position)));
    }

    @Test void reentrantCallbacksHaveIndependentLocalTraversal() {
        var expected = reentrant(false); var actual = reentrant(true);
        assertEquals(expected, actual);
        assertEquals(List.of("first0", "first1", "second1", "second0"), actual);
    }

    @Test void unknownListsRetainTheirActualIteratorInsteadOfIndexedReads() {
        var calls = new ArrayList<String>();
        ChunkNoiseSampler.BlockStateSampler a = p -> { calls.add("a"); return null; };
        ChunkNoiseSampler.BlockStateSampler b = p -> { calls.add("b"); return Blocks.DIAMOND_BLOCK.getDefaultState(); };
        var list = new AbstractList<ChunkNoiseSampler.BlockStateSampler>() {
            @Override public int size() { throw new AssertionError("custom size read"); }
            @Override public ChunkNoiseSampler.BlockStateSampler get(int index) { throw new AssertionError("custom indexed read"); }
            @Override public Iterator<ChunkNoiseSampler.BlockStateSampler> iterator() { return List.of(b, a).iterator(); }
        };
        var source = new ChainedBlockSource(list);
        assertSame(Blocks.DIAMOND_BLOCK.getDefaultState(), NativeBlockSourceSampling.sample(source, new MutablePosition()));
        assertEquals(List.of("b"), calls, "unknown iterator order is the native contract");
    }

    @Test void mutableListsKeepNativeFailFastAndForeignSourcesAreCalledExactlyOnce() {
        var list = new ArrayList<ChunkNoiseSampler.BlockStateSampler>();
        list.add(p -> { list.add(ignored -> null); return null; });
        var source = new ChainedBlockSource(list);
        assertThrows(ConcurrentModificationException.class, () -> NativeBlockSourceSampling.sample(source, new MutablePosition()));
        var position = new MutablePosition(); var calls = new int[1];
        ChunkNoiseSampler.BlockStateSampler foreign = p -> { assertSame(position, p); calls[0]++; return Blocks.EMERALD_BLOCK.getDefaultState(); };
        assertSame(Blocks.EMERALD_BLOCK.getDefaultState(), NativeBlockSourceSampling.sample(foreign, position));
        assertEquals(1, calls[0]);
    }

    private record RandomChain(ChainedBlockSource source, CheckedRandom random, List<String> calls) { }
    private static RandomChain randomChain(int seed, boolean firstWins) {
        var random = new CheckedRandom(seed); var calls = new ArrayList<String>();
        ChunkNoiseSampler.BlockStateSampler first = p -> { calls.add("first"); random.nextLong(); return firstWins ? Blocks.EMERALD_BLOCK.getDefaultState() : null; };
        ChunkNoiseSampler.BlockStateSampler second = p -> { calls.add("second"); return random.nextBoolean() ? Blocks.GOLD_BLOCK.getDefaultState() : Blocks.DIAMOND_BLOCK.getDefaultState(); };
        return new RandomChain(new ChainedBlockSource(ImmutableList.of(first, second)), random, calls);
    }

    private static List<String> reentrant(boolean optimized) {
        var calls = new ArrayList<String>(); var depth = new int[1]; var owner = new ChainedBlockSource[1];
        ChunkNoiseSampler.BlockStateSampler first = p -> {
            calls.add("first" + depth[0]);
            if (depth[0] == 0) {
                depth[0]++;
                try { assertSame(Blocks.GOLD_BLOCK.getDefaultState(), optimized ? NativeBlockSourceSampling.sample(owner[0], p) : owner[0].sample(p)); }
                finally { depth[0]--; }
            }
            return null;
        };
        ChunkNoiseSampler.BlockStateSampler second = p -> { calls.add("second" + depth[0]); return depth[0] == 0 ? Blocks.DIAMOND_BLOCK.getDefaultState() : Blocks.GOLD_BLOCK.getDefaultState(); };
        owner[0] = new ChainedBlockSource(ImmutableList.of(first, second));
        assertSame(Blocks.DIAMOND_BLOCK.getDefaultState(), optimized ? NativeBlockSourceSampling.sample(owner[0], new MutablePosition()) : owner[0].sample(new MutablePosition()));
        return calls;
    }

    private static final class MutablePosition implements DensityFunction.NoisePos {
        private int y;
        @Override public int blockX() { return -17; }
        @Override public int blockY() { return y; }
        @Override public int blockZ() { return 31; }
    }
}
