package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;
import net.minecraft.block.Blocks;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.structure.StructureTemplate;
import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.Test;

class GenerationTemplateBlockIndexTest {
    @Test void actualNativePaletteRetainsLazyLiveInputMutableCachedListsOrderAndNullKeys() throws Exception {
        WorldgenSampling.registries();
        var first = info(0, Blocks.STONE.getDefaultState());
        var second = info(1, Blocks.AIR.getDefaultState());
        var third = info(2, Blocks.STONE.getDefaultState());
        var source = new ArrayList<>(List.of(first, second, third)); var palette = palette(source);
        assertSame(source, palette.getAll(), "native getAll still exposes the original source list");
        var missing = palette.getAllOf(Blocks.DIRT); assertTrue(missing.isEmpty());
        var nullKey = palette.getAllOf(null); assertTrue(nullKey.isEmpty()); assertSame(nullKey, palette.getAllOf(null));
        var appended = info(3, Blocks.STONE.getDefaultState()); source.add(appended);
        var stone = palette.getAllOf(Blocks.STONE);
        assertEquals(List.of(first, third, appended), stone, "first lookup sees current source contents in native encounter order");
        assertSame(first, stone.get(0)); assertSame(first.nbt(), stone.get(0).nbt());
        assertSame(stone, palette.getAllOf(Blocks.STONE));
        stone.remove(0); stone.add(second);
        assertEquals(List.of(third, appended, second), palette.getAllOf(Blocks.STONE), "native cached result remains mutable and shared");
        source.add(info(4, Blocks.DIRT.getDefaultState()));
        assertSame(missing, palette.getAllOf(Blocks.DIRT)); assertTrue(missing.isEmpty(), "native cached empty results do not acquire later source edits");
        nullKey.add(second); assertSame(second, palette.getAllOf(null).get(0));
    }

    @Test void actualNativeConcurrentDifferentKeyIndexCreationCannotCorruptThePaletteMap() throws Exception {
        WorldgenSampling.registries();
        var source = new GatedInfos(List.of(info(0, Blocks.STONE.getDefaultState()), info(1, Blocks.AIR.getDefaultState())));
        var palette = palette(source);
        Worker<List<StructureTemplate.StructureBlockInfo>> first = worker(() -> palette.getAllOf(Blocks.STONE));
        Worker<List<StructureTemplate.StructureBlockInfo>> second = null;
        try {
            assertTrue(source.entered.await(5, TimeUnit.SECONDS));
            second = worker(() -> palette.getAllOf(Blocks.AIR));
            awaitPaletteMonitorOrCompletion(first, second);
            // With the original HashMap, the second key finishes while the first callback
            // is suspended, deterministically changing modCount before its publication.
            // With the repair it waits on this palette's own index monitor instead.
            source.release.countDown();
            assertEquals(List.of(source.get(0)), first.result.get(5, TimeUnit.SECONDS));
            assertEquals(List.of(source.get(1)), second.result.get(5, TimeUnit.SECONDS));
            assertSame(first.result.join(), palette.getAllOf(Blocks.STONE));
            assertSame(second.result.join(), palette.getAllOf(Blocks.AIR));
        } finally {
            source.release.countDown(); first.finish(); if (second != null) second.finish();
        }
    }

    @Test void oneBlockedPaletteDoesNotSerializeAnIndependentTemplatePalette() throws Exception {
        WorldgenSampling.registries();
        var source = new GatedInfos(List.of(info(0, Blocks.STONE.getDefaultState())));
        var held = palette(source); var other = palette(new ArrayList<>(List.of(info(1, Blocks.JIGSAW.getDefaultState()))));
        var first = worker(() -> held.getAllOf(Blocks.STONE));
        Worker<List<StructureTemplate.StructureBlockInfo>> independent = null;
        try {
            assertTrue(source.entered.await(5, TimeUnit.SECONDS));
            independent = worker(() -> other.getAllOf(Blocks.JIGSAW));
            assertEquals(other.getAll(), independent.result.get(5, TimeUnit.SECONDS), "independent template indexing stays parallel");
        } finally {
            source.release.countDown(); first.finish(); if (independent != null) independent.finish();
        }
    }

    @Test void actualNativeConcurrentSameKeyReadersKeepOnePublishedListIdentity() throws Exception {
        WorldgenSampling.registries();
        var source = new ArrayList<StructureTemplate.StructureBlockInfo>();
        for (int i = 0; i < 2048; i++) source.add(info(i, (i % 2 == 0 ? Blocks.STRUCTURE_BLOCK : Blocks.STONE).getDefaultState()));
        var palette = palette(source); var start = new CountDownLatch(1);
        var readers = new ArrayList<Worker<List<StructureTemplate.StructureBlockInfo>>>();
        try {
            for (int i = 0; i < 8; i++) readers.add(worker(() -> {
                assertTrue(start.await(5, TimeUnit.SECONDS));
                var result = palette.getAllOf(Blocks.STRUCTURE_BLOCK);
                for (int repeat = 0; repeat < 100; repeat++) assertSame(result, palette.getAllOf(Blocks.STRUCTURE_BLOCK));
                return result;
            }));
            start.countDown(); var expected = readers.get(0).result.get(5, TimeUnit.SECONDS);
            assertEquals(source.stream().filter(info -> info.state().isOf(Blocks.STRUCTURE_BLOCK)).toList(), expected);
            for (var reader : readers) assertSame(expected, reader.result.get(5, TimeUnit.SECONDS));
        } finally { start.countDown(); for (var reader : readers) reader.finish(); }
    }

    private static StructureTemplate.StructureBlockInfo info(int x, net.minecraft.block.BlockState state) {
        var nbt = new NbtCompound(); nbt.putInt("identity", x);
        return new StructureTemplate.StructureBlockInfo(new BlockPos(x, 3, -4), state, nbt);
    }
    private static StructureTemplate.PalettedBlockInfoList palette(List<StructureTemplate.StructureBlockInfo> infos) throws Exception {
        // The actual native constructor is package-private; no substitute implementation is tested.
        var constructor = StructureTemplate.PalettedBlockInfoList.class.getDeclaredConstructor(List.class);
        constructor.setAccessible(true); return constructor.newInstance(infos);
    }
    private static void awaitPaletteMonitorOrCompletion(Worker<?> first, Worker<?> second) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        var threads = ManagementFactory.getThreadMXBean();
        while (!second.result.isDone()) {
            var state = threads.getThreadInfo(second.thread.getId());
            if (state != null && state.getThreadState() == Thread.State.BLOCKED && state.getLockOwnerId() == first.thread.getId()) return;
            if (System.nanoTime() >= deadline) fail("second native index neither completed nor waited on the first palette index");
            Thread.yield();
        }
    }
    private static <T> Worker<T> worker(Callable<T> action) {
        var result = new CompletableFuture<T>();
        var thread = new Thread(() -> {
            try { result.complete(action.call()); }
            catch (Throwable failure) { result.completeExceptionally(failure); }
        }, "native-template-index-test");
        thread.start(); return new Worker<>(thread, result);
    }
    private record Worker<T>(Thread thread, CompletableFuture<T> result) {
        void finish() throws InterruptedException { thread.join(TimeUnit.SECONDS.toMillis(5)); if (thread.isAlive()) { thread.interrupt(); fail("native index worker remained alive"); } }
    }
    private static final class GatedInfos extends ArrayList<StructureTemplate.StructureBlockInfo> {
        final CountDownLatch entered = new CountDownLatch(1), release = new CountDownLatch(1);
        private final AtomicBoolean gate = new AtomicBoolean(true);
        GatedInfos(List<StructureTemplate.StructureBlockInfo> source) { super(source); }
        @Override public Stream<StructureTemplate.StructureBlockInfo> stream() {
            return super.stream().peek(info -> {
                if (!gate.compareAndSet(true, false)) return;
                entered.countDown();
                try { if (!release.await(5, TimeUnit.SECONDS)) throw new AssertionError("native palette source was not released"); }
                catch (InterruptedException failure) { Thread.currentThread().interrupt(); throw new AssertionError(failure); }
            });
        }
    }
}
