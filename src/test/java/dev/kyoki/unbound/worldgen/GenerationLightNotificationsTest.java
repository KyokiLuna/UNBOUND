package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.Random;
import java.util.concurrent.atomic.AtomicInteger;
import it.unimi.dsi.fastutil.longs.LongConsumer;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkSectionPos;
import net.minecraft.world.BlockView;
import net.minecraft.world.LightType;
import net.minecraft.world.chunk.ChunkProvider;
import net.minecraft.world.chunk.light.BlockLightStorage;
import net.minecraft.world.chunk.light.LightSourceView;
import net.minecraft.world.chunk.light.SkyLightStorage;
import org.junit.jupiter.api.Test;

class GenerationLightNotificationsTest {
    @Test void reentrantPublicationKeepsPendingNotificationsWithTheirOwningStorage() {
        WorldgenSampling.registries();
        var first = new Source();
        var second = new Source();
        var block = new BlockProbe(first);
        var sky = new SkyProbe(second);
        long section = ChunkSectionPos.asLong(-1, 0, 1);
        block.ready(section);
        sky.ready(section);
        block.publish();
        sky.publish();
        first.updates.clear();
        second.updates.clear();

        long interior = BlockPos.asLong(-8, 7, 24);
        long corner = BlockPos.asLong(-16, 0, 16);
        var expectedBlock = new LongOpenHashSet();
        var expectedSky = new LongOpenHashSet();
        ChunkSectionPos.forEachChunkSectionAround(interior, expectedBlock::add);
        ChunkSectionPos.forEachChunkSectionAround(corner, expectedSky::add);
        block.write(interior, 3);
        sky.write(interior, 4);
        first.callback = () -> sky.write(corner, 12);
        block.publish();
        assertEquals(expectedBlock, first.updates);
        assertTrue(block.pending().isEmpty());
        assertEquals(expectedSky, sky.pending());
        assertTrue(second.updates.isEmpty());
        sky.publish();
        assertEquals(expectedSky, second.updates);
        assertTrue(sky.pending().isEmpty());
        assertEquals(12, sky.raw(corner));

        first.callback = null;
        block.write(corner, 8);
        assertEquals(expectedSky, block.pending(), "publishing sky cannot consume a later block write");
        assertTrue(sky.pending().isEmpty());
    }

    @Test void oneCoveredCuboidMatchesNativeForSignedFacesCornersAndRepeatedWrites() {
        var memo = new GenerationLightNotifications();
        var actual = new LongOpenHashSet(); var expected = new LongOpenHashSet();
        var nativeCalls = new AtomicInteger(); var memoCalls = new AtomicInteger();
        LongConsumer collect = section -> { memoCalls.incrementAndGet(); actual.add(section); };
        var random = new Random(190701);
        for (int i = 0; i < 6000; i++) {
            int x = (i / 5) % 5 * 16 - 32, y = (i / 25) % 5 * 16 - 32, z = (i / 125) % 5 * 16 - 32;
            if ((i & 7) == 0) { x += random.nextInt(16); y += random.nextInt(16); z += random.nextInt(16); }
            long position = BlockPos.asLong(x, y, z);
            ChunkSectionPos.forEachChunkSectionAround(position, section -> { nativeCalls.incrementAndGet(); expected.add(section); });
            memo.around(position, collect);
            assertEquals(expected, actual, "same native section union after signed face/corner/repeated write " + i);
            if (i % 997 == 996) { actual.clear(); expected.clear(); memo.cleared(); }
        }
        assertTrue(memoCalls.get() < nativeCalls.get(), "the exact repeated coverage avoids native set insertions");
        var corner = BlockPos.asLong(-16, -16, -16); actual.clear(); memo.cleared();
        memo.around(corner, actual::add); int calls = memoCalls.get();
        memo.around(BlockPos.asLong(-15, -15, -15), collect);
        assertEquals(calls, memoCalls.get(), "the interior section is a subset of the previous complete corner cuboid");
    }

    @Test void failedConsumerNeverPublishesIncompleteCoverage() {
        var memo = new GenerationLightNotifications(); var actual = new LongOpenHashSet();
        long position = BlockPos.asLong(-16, 0, 16); var calls = new AtomicInteger();
        assertThrows(IllegalStateException.class, () -> memo.around(position, section -> {
            actual.add(section);
            if (calls.incrementAndGet() == 2) throw new IllegalStateException("native consumer failure");
        }));
        int before = calls.get();
        memo.around(position, section -> { calls.incrementAndGet(); actual.add(section); });
        var expected = new LongOpenHashSet(); ChunkSectionPos.forEachChunkSectionAround(position, expected::add);
        assertEquals(expected, actual);
        assertEquals(8, calls.get() - before, "retry visits the complete native corner after a partial failed visit");
    }

    @Test void clearDuringReentrantConsumerCannotCertifyTheLostPrefix() {
        var memo = new GenerationLightNotifications(); var actual = new LongOpenHashSet();
        long position = BlockPos.asLong(0, -16, 16); var calls = new AtomicInteger();
        memo.around(position, section -> {
            actual.add(section);
            if (calls.incrementAndGet() == 2) {
                actual.clear(); memo.cleared();
                memo.around(BlockPos.asLong(8, -8, 24), actual::add);
            }
        });
        var expected = new LongOpenHashSet(); ChunkSectionPos.forEachChunkSectionAround(position, expected::add);
        assertNotEquals(expected, actual, "the mid-visit clear really removed an earlier native corner");
        int before = calls.get();
        memo.around(position, section -> { calls.incrementAndGet(); actual.add(section); });
        assertEquals(expected, actual);
        assertEquals(8, calls.get() - before, "coverage invalidated inside a reentrant visit is rebuilt completely");
    }

    @Test void actualBlockAndSkyStoresPreserveEveryWriteDirtySectionAndNotification() {
        WorldgenSampling.registries();
        for (boolean sky : new boolean[]{false, true}) {
            var source = new Source(); Probe store = sky ? new SkyProbe(source) : new BlockProbe(source);
            for (int z = -2; z <= 2; z++) for (int y = -2; y <= 2; y++) for (int x = -2; x <= 2; x++)
                store.ready(ChunkSectionPos.asLong(x, y, z));
            store.publish(); source.updates.clear();
            var expected = new LongOpenHashSet(); var dirty = new LongOpenHashSet();
            for (int batch = 0; batch < 3; batch++) {
                for (int i = 0; i < 2048; i++) {
                    int x = (i / 5) % 35 - 17, y = (i / 7) % 35 - 17, z = (i / 11) % 35 - 17;
                    long position = BlockPos.asLong(x, y, z); int value = 1 + (i + batch) % 15;
                    store.write(position, value);
                    assertEquals(value, store.raw(position), "the actual native voxel write stays intact");
                    ChunkSectionPos.forEachChunkSectionAround(position, expected::add); dirty.add(ChunkSectionPos.fromBlockPos(position));
                }
                assertEquals(expected, store.pending(), "actual " + (sky ? "SKY" : "BLOCK") + " set equals untouched native iterator union");
                assertEquals(dirty, store.dirty(), "all actual native copy-on-write dirty sections remain");
                store.publish();
                assertEquals(expected, source.updates, "native callbacks receive exactly the expected section set");
                assertTrue(store.pending().isEmpty()); assertTrue(store.dirty().isEmpty());
                expected.clear(); dirty.clear(); source.updates.clear();
            }
        }
    }

    @Test void nativeCallbackFailureKeepsUnconsumedCoverageAndRetryNotifications() {
        WorldgenSampling.registries();
        for (boolean sky : new boolean[]{false, true}) {
            var source = new Source(); Probe store = sky ? new SkyProbe(source) : new BlockProbe(source);
            store.ready(ChunkSectionPos.asLong(0, 0, 0)); store.publish(); source.updates.clear();
            long first = BlockPos.asLong(8, 8, 8), second = BlockPos.asLong(15, 15, 15);
            store.write(first, 3); var expected = store.pending();
            source.callback = () -> { throw new IllegalStateException("native notification failure"); };
            assertThrows(IllegalStateException.class, store::publish);
            assertEquals(expected, store.pending(), "a failed native callback has not consumed the pending set");
            source.callback = null; source.updates.clear(); store.write(second, 7);
            ChunkSectionPos.forEachChunkSectionAround(second, expected::add);
            assertEquals(expected, store.pending()); store.publish();
            assertEquals(expected, source.updates); assertTrue(store.pending().isEmpty());
        }
    }

    @Test void nativeReentrantWriteThenConsumptionCannotLeaveStaleMemoCoverage() {
        WorldgenSampling.registries();
        for (boolean sky : new boolean[]{false, true}) {
            var source = new Source(); Probe store = sky ? new SkyProbe(source) : new BlockProbe(source);
            store.ready(ChunkSectionPos.asLong(0, 0, 0)); store.publish(); source.updates.clear();
            long first = BlockPos.asLong(8, 8, 8), reentrant = BlockPos.asLong(9, 9, 9);
            store.write(first, 3); var callbacks = new AtomicInteger();
            source.callback = () -> { if (callbacks.getAndIncrement() == 0) store.write(reentrant, 4); };
            store.publish(); assertEquals(4, store.raw(reentrant)); assertTrue(store.pending().isEmpty());
            source.callback = null; source.updates.clear(); store.write(reentrant, 6);
            var expected = new LongOpenHashSet(); ChunkSectionPos.forEachChunkSectionAround(reentrant, expected::add);
            assertEquals(expected, store.pending(), "clear after native callback must reset even coverage produced during callback reentry");
            store.publish(); assertEquals(expected, source.updates); assertEquals(6, store.raw(reentrant));
        }
    }

    private interface Probe {
        void ready(long section); void write(long position, int value); int raw(long position);
        LongSet pending(); LongSet dirty(); void publish();
    }
    private static final class BlockProbe extends BlockLightStorage implements Probe {
        BlockProbe(ChunkProvider source) { super(source); }
        @Override public void ready(long section) { setSectionStatus(section, false); }
        @Override public void write(long position, int value) { set(position, value); }
        @Override public int raw(long p) { return getLightSection(ChunkSectionPos.fromBlockPos(p), true).get(BlockPos.unpackLongX(p) & 15, BlockPos.unpackLongY(p) & 15, BlockPos.unpackLongZ(p) & 15); }
        @Override public LongSet pending() { return new LongOpenHashSet(notifySections); }
        @Override public LongSet dirty() { return new LongOpenHashSet(dirtySections); }
        @Override public void publish() { notifyChanges(); }
    }
    private static final class SkyProbe extends SkyLightStorage implements Probe {
        SkyProbe(ChunkProvider source) { super(source); }
        @Override public void ready(long section) { setSectionStatus(section, false); }
        @Override public void write(long position, int value) { set(position, value); }
        @Override public int raw(long p) { return getLightSection(ChunkSectionPos.fromBlockPos(p), true).get(BlockPos.unpackLongX(p) & 15, BlockPos.unpackLongY(p) & 15, BlockPos.unpackLongZ(p) & 15); }
        @Override public LongSet pending() { return new LongOpenHashSet(notifySections); }
        @Override public LongSet dirty() { return new LongOpenHashSet(dirtySections); }
        @Override public void publish() { notifyChanges(); }
    }
    private static final class Source implements ChunkProvider {
        final LongSet updates = new LongOpenHashSet(); Runnable callback;
        @Override public LightSourceView getChunk(int x, int z) { return null; }
        @Override public void onLightUpdate(LightType type, ChunkSectionPos section) {
            updates.add(section.asLong()); if (callback != null) callback.run();
        }
        @Override public BlockView getWorld() { return new BlockView() {
            @Override public int getBottomY() { return -64; }
            @Override public int getHeight() { return 128; }
            @Override public BlockState getBlockState(BlockPos pos) { return Blocks.AIR.getDefaultState(); }
            @Override public BlockEntity getBlockEntity(BlockPos pos) { return null; }
            @Override public net.minecraft.fluid.FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
        }; }
    }
}
