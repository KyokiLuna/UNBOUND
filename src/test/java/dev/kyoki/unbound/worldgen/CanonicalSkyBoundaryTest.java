package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.serialization.Lifecycle;
import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.pager.mc.CanonicalSkyBoundary;
import dev.kyoki.unbound.pager.mc.CanonicalSkyDomain;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.FrameConstants;
import dev.kyoki.unbound.spatial.SimulationOrigin;
import dev.kyoki.unbound.spatial.SpaceId;
import net.minecraft.block.Blocks;
import net.minecraft.nbt.NbtElement;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.SimpleRegistry;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.HeightLimitView;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.chunk.UpgradeData;
import net.minecraft.world.chunk.ChunkProvider;
import net.minecraft.world.chunk.PalettedContainer;
import net.minecraft.world.chunk.light.LightSourceView;
import net.minecraft.world.BlockView;
import org.junit.jupiter.api.Test;

class CanonicalSkyBoundaryTest {
    @Test void parallelBoundaryReadersEncodePrivateCopiesWithoutEnteringTheSharedNativeGuard() throws Exception {
        WorldgenSampling.registries();
        var states = new ImmutableBlocks();
        states.swapUnsafe(3, 4, 5, Blocks.GLOWSTONE.getDefaultState());
        var frame = FrameState.zero(new SpaceId("unbound:overworld")); var position = new ChunkPos(2, -3);
        var workers = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var start = new java.util.concurrent.CountDownLatch(1);
            var first = workers.submit(() -> { assertTrue(start.await(5, java.util.concurrent.TimeUnit.SECONDS)); return CanonicalSkyBoundary.fromPalettes(frame, position, -1, states, 1, states); });
            var second = workers.submit(() -> { assertTrue(start.await(5, java.util.concurrent.TimeUnit.SECONDS)); return CanonicalSkyBoundary.fromPalettes(frame, position, -1, states, 1, states); });
            start.countDown();
            var a = first.get(5, java.util.concurrent.TimeUnit.SECONDS); var b = second.get(5, java.util.concurrent.TimeUnit.SECONDS);
            assertEquals(a.blocks(), b.blocks()); assertEquals(a.lowerBlocks(), b.lowerBlocks());
            assertEquals(0, states.exclusiveAccess.get(), "native encoding must never lock the shared immutable source");
            var target = chunk(); CanonicalSkyBoundary.attach(target, a);
            assertTrue(CanonicalSkyBoundary.state(target, new BlockPos(35, -12, -43)).isOf(Blocks.GLOWSTONE));
            assertTrue(CanonicalSkyBoundary.state(target, new BlockPos(35, 20, -43)).isOf(Blocks.GLOWSTONE));
        } finally {
            workers.shutdownNow(); assertTrue(workers.awaitTermination(5, java.util.concurrent.TimeUnit.SECONDS));
        }
    }

    private static final class ImmutableBlocks extends PalettedContainer<net.minecraft.block.BlockState> {
        final java.util.concurrent.atomic.AtomicInteger exclusiveAccess = new java.util.concurrent.atomic.AtomicInteger();
        ImmutableBlocks() { super(net.minecraft.block.Block.STATE_IDS, Blocks.AIR.getDefaultState(), PaletteProvider.BLOCK_STATE); }
        @Override public void lock() { exclusiveAccess.incrementAndGet(); throw new AssertionError("Boundary reader entered the shared native LockHelper"); }
        @Override public void unlock() { throw new AssertionError("Boundary reader entered the shared native LockHelper"); }
    }

    @Test void ordinaryDynamicViewsRetainTheOriginalWorldSemanticsAndHeight() {
        var lookups = new java.util.concurrent.atomic.AtomicInteger();
        var original = new BlockView() {
            @Override public int getBottomY() { return 0; }
            @Override public int getHeight() { return 16; }
            @Override public net.minecraft.block.entity.BlockEntity getBlockEntity(BlockPos position) { return null; }
            @Override public net.minecraft.block.BlockState getBlockState(BlockPos position) { return Blocks.GOLD_BLOCK.getDefaultState(); }
            @Override public net.minecraft.fluid.FluidState getFluidState(BlockPos position) { return getBlockState(position).getFluidState(); }
        };
        var provider = new ChunkProvider() {
            @Override public LightSourceView getChunk(int x, int z) { lookups.incrementAndGet(); return null; }
            @Override public BlockView getWorld() { return original; }
        };
        var view = CanonicalSkyBoundary.view(provider, () -> null);
        var ordinaryChunk = chunk();
        assertSame(ordinaryChunk, CanonicalSkyBoundary.geometry(ordinaryChunk, null), "an ordinary native cutoff keeps its original chunk and height view");
        assertSame(original, CanonicalSkyBoundary.geometry(original, null));
        assertEquals(original.getBottomY(), view.getBottomY()); assertEquals(original.getHeight(), view.getHeight());
        assertTrue(view.getBlockState(new BlockPos(3, 8, 4)).isOf(Blocks.GOLD_BLOCK));
        assertEquals(0, lookups.get(), "ordinary body queries retain the original world path");
        assertTrue(view.getBlockState(new BlockPos(3, 16, 4)).isOf(Blocks.GOLD_BLOCK));
        assertEquals(1, lookups.get(), "an absent excluded proof delegates to the original view");
    }

    @Test void bothExcludedRowsRemainRealImmutableGeometryForNativeStateAndDynamicViews() {
        var target = chunk(); var below = chunk(); var above = chunk();
        var frame = FrameState.zero(new SpaceId("unbound:overworld"));
        below.setBlockState(new BlockPos(35, 15, -44), Blocks.GLOWSTONE.getDefaultState(), false);
        above.setBlockState(new BlockPos(35, 0, -44), Blocks.STONE.getDefaultState(), false);
        var proof = CanonicalSkyBoundary.fromPalettes(frame, target.getPos(), -1, below.getSection(0).getBlockStateContainer(), 1, above.getSection(0).getBlockStateContainer());
        CanonicalSkyBoundary.attach(target, proof);
        var low = new BlockPos(35, -1, -44); var high = new BlockPos(35, 16, -44);
        assertTrue(target.getBlockState(low).isAir());
        assertTrue(CanonicalSkyBoundary.state(target, low).isOf(Blocks.GLOWSTONE));
        assertTrue(CanonicalSkyBoundary.state(target, high).isOf(Blocks.STONE));
        below.setBlockState(new BlockPos(35, 15, -44), Blocks.AIR.getDefaultState(), false);
        above.setBlockState(new BlockPos(35, 0, -44), Blocks.AIR.getDefaultState(), false);
        var provider = new ChunkProvider() {
            @Override public LightSourceView getChunk(int x, int z) { return x == 2 && z == -3 ? target : null; }
            @Override public BlockView getWorld() { return target; }
        };
        var real = CanonicalSkyBoundary.view(provider, () -> null);
        assertTrue(real.getBlockState(low).isOf(Blocks.GLOWSTONE));
        assertTrue(real.getBlockState(high).isOf(Blocks.STONE));
        assertTrue(proof.matchesWindow(frame, target.getPos(), 0, 1));
        assertFalse(proof.matchesWindow(frame.movedPages(1), target.getPos(), 0, 1));
        var bubble = CanonicalSkyBoundary.view(provider, () -> CanonicalSkyDomain.Domain.amplified(0, 16));
        assertTrue(bubble.getBlockState(low).isAir()); assertTrue(bubble.getBlockState(high).isAir(), "D26 AIR geometry wins beyond its source band");
    }

    @Test void preparedPaletteTravelsWithItsChunkAndIsImmutableAfterNativePaletteMutation() {
        var source = chunk(); var target = chunk();
        source.setBlockState(new BlockPos(35, 0, -44), Blocks.STONE.getDefaultState(), false);
        var proof = CanonicalSkyBoundary.fromSection(FrameState.zero(new SpaceId("unbound:overworld")), source.getPos(), 16, source.getSection(0));
        CanonicalSkyBoundary.attach(source, proof); CanonicalSkyBoundary.transfer(source, target);
        var before = proof.blocks();
        source.setBlockState(new BlockPos(35, 0, -44), Blocks.DIAMOND_BLOCK.getDefaultState(), false);
        assertEquals(before, CanonicalSkyBoundary.attached(target).blocks());
        var changed = proof.blocks(); changed.getList("palette", NbtElement.COMPOUND_TYPE).getCompound(0).putString("Name", "minecraft:changed");
        assertEquals(before, proof.blocks(), "callers cannot mutate the cached serialized proof");
        var encoded = CanonicalSkyBoundary.encode(16, before); encoded.getCompound("block_states").putString("changed", "yes");
        assertEquals(before, proof.blocks());
    }

    @Test void aPreparedInteriorRowNeverOverridesLiveBodyGeometry() {
        var target = chunk(); var captured = chunk();
        var position = new BlockPos(35, 4, -44);
        captured.setBlockState(position, Blocks.GOLD_BLOCK.getDefaultState(), false);
        CanonicalSkyBoundary.attach(target, CanonicalSkyBoundary.fromSection(
                FrameState.zero(new SpaceId("unbound:overworld")), target.getPos(), 0, captured.getSection(0)));
        target.setBlockState(position, Blocks.DIAMOND_BLOCK.getDefaultState(), false);
        assertTrue(CanonicalSkyBoundary.state(target, position).isOf(Blocks.DIAMOND_BLOCK));
        assertTrue(CanonicalSkyBoundary.state(target, position.up(16)).isAir());
        assertTrue(CanonicalSkyBoundary.state(target, position.down(16)).isAir());
        CanonicalSkyBoundary.attach(target, null);
        assertTrue(CanonicalSkyBoundary.state(target, position).isOf(Blocks.DIAMOND_BLOCK));
        assertTrue(CanonicalSkyBoundary.state(null, position).isOf(Blocks.BEDROCK));
    }

    @Test void symbolicOwnerAcceptsExactHorizontalTranslationAndRejectsAStaleVerticalPage() {
        var huge = ExactInteger.pow2(ExactInteger.TEN.pow(100)); var pos = new ChunkPos(2, -3);
        var frame = new FrameState(new SimulationOrigin(new SpaceId("unbound:overworld"), huge, huge.negate()), huge, 7);
        var proof = CanonicalSkyBoundary.fromSection(frame, pos, 48, chunk().getSection(0));
        assertTrue(proof.matches(frame, pos, 48));
        assertFalse(proof.matches(frame.movedPages(1), pos, 48));
        var shifted = frame.moved(ExactInteger.ONE, ExactInteger.ZERO, ExactInteger.ZERO);
        assertTrue(proof.matches(shifted, new ChunkPos(pos.x - FrameConstants.SECTOR_CHUNKS, pos.z), 48));
        assertFalse(proof.matches(shifted, pos, 48));
    }

    private static ProtoChunk chunk() {
        var lookup = WorldgenSampling.registries();
        var biomes = new SimpleRegistry<Biome>(RegistryKeys.BIOME, Lifecycle.stable());
        Registry.register(biomes, BiomeKeys.PLAINS, lookup.getWrapperOrThrow(RegistryKeys.BIOME).getOrThrow(BiomeKeys.PLAINS).value());
        return new ProtoChunk(new ChunkPos(2, -3), UpgradeData.NO_UPGRADE_DATA, HeightLimitView.create(0, 16), biomes, null);
    }
}
