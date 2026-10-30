package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import it.unimi.dsi.fastutil.shorts.ShortArrayList;
import it.unimi.dsi.fastutil.shorts.ShortList;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.nbt.NbtList;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.tick.ChunkTickScheduler;
import net.minecraft.world.tick.OrderedTick;
import net.minecraft.world.tick.Tick;
import net.minecraft.world.tick.TickPriority;
import org.junit.jupiter.api.Test;

class GenerationOrderingTest {
    @Test void initialPendingOrderDoesNotDependOnProducerCompletionOrder() {
        var first = new Tick<>("sand", new BlockPos(2, 60, 1), 2, TickPriority.NORMAL);
        var second = new Tick<>("water", new BlockPos(1, 60, 1), 5, TickPriority.NORMAL);
        var third = new Tick<>("gravel", new BlockPos(5, 60, 1), 2, TickPriority.NORMAL);
        var a = new ChunkTickScheduler<>(List.of(first, second, third));
        var b = new ChunkTickScheduler<>(List.of(third, first, second));
        logical(a).unbound$normalizeFresh(value -> value);
        logical(b).unbound$normalizeFresh(value -> value);
        a.disable(100); b.disable(100);
        assertEquals(drain(a), drain(b));
    }

    @Test void executionOrderSurvivesSerializationInsteadOfHeapIterationOrder() {
        var scheduler = new ChunkTickScheduler<String>();
        logical(scheduler);
        scheduler.scheduleTick(new OrderedTick<>("first", new BlockPos(1, 60, 1), 101, TickPriority.NORMAL, 7));
        scheduler.scheduleTick(new OrderedTick<>("last", new BlockPos(2, 60, 1), 103, TickPriority.NORMAL, 9));
        scheduler.scheduleTick(new OrderedTick<>("middle", new BlockPos(3, 60, 1), 102, TickPriority.NORMAL, 8));
        scheduler.scheduleTick(new OrderedTick<>("same-time-first", new BlockPos(4, 60, 1), 102, TickPriority.NORMAL, 5));
        NbtList nbt = scheduler.toNbt(100, value -> value);
        var restored = ChunkTickScheduler.create(nbt, Optional::of, new ChunkPos(0, 0));
        restored.disable(100);
        assertEquals(drain(scheduler), drain(restored));
    }

    @Test void loadedPendingTiesKeepTheirSavedOrder() {
        var laterNameFirst = new Tick<>("z", new BlockPos(9, 60, 1), 2, TickPriority.NORMAL);
        var earlierNameSecond = new Tick<>("a", new BlockPos(1, 60, 1), 2, TickPriority.NORMAL);
        var scheduler = new ChunkTickScheduler<>(List.of(laterNameFirst, earlierNameSecond));
        logical(scheduler); // Loaded schedulers are marked, but do not pass through fresh normalization.
        NbtList nbt = scheduler.toNbt(100, value -> value);
        assertEquals("z", nbt.getCompound(0).getString("i"));
        assertEquals("a", nbt.getCompound(1).getString("i"));
    }

    @Test void postProcessingSortPreservesEveryDuplicate() {
        ShortList positions = new ShortArrayList(new short[]{9, 3, 9, 1});
        GenerationOrdering.postProcessing(new ShortList[]{null, positions});
        assertArrayEquals(new short[]{1, 3, 9, 9}, positions.toShortArray());
    }

    @Test void generationCallbackClockRestoresAcrossNestedFailures() {
        var outer = new OrderedTick<>("water", new BlockPos(1, 60, 1), 105, TickPriority.NORMAL, 0);
        assertNull(GenerationOrdering.relativePostProcessingTick(outer));
        GenerationOrdering.postProcessing(100, () -> {
            assertEquals(5, GenerationOrdering.relativePostProcessingTick(outer).delay());
            assertThrows(IllegalStateException.class, () -> GenerationOrdering.postProcessing(500, () -> {
                var inner = new OrderedTick<>("water", outer.pos(), 515, TickPriority.NORMAL, 0);
                assertEquals(15, GenerationOrdering.relativePostProcessingTick(inner).delay());
                throw new IllegalStateException("nested callback failed");
            }));
            assertEquals(5, GenerationOrdering.relativePostProcessingTick(outer).delay());
        });
        assertFalse(GenerationOrdering.inPostProcessing());
        assertThrows(IllegalStateException.class, () -> GenerationOrdering.postProcessing(700,
                () -> { throw new IllegalStateException("outer callback failed"); }));
        assertNull(GenerationOrdering.relativePostProcessingTick(outer));
    }

    @Test void unactivatedNativeTicksRetainDelayThroughSaveReadAndFirstWinsDeduplication() {
        var saved = new Tick<>("saved", new BlockPos(1, 60, 1), -7, TickPriority.NORMAL);
        var scheduler = new ChunkTickScheduler<>(List.of(saved));
        logical(scheduler);
        var water = new BlockPos(2, 60, 1);
        GenerationOrdering.postProcessing(100, () -> {
            scheduler.scheduleTick(new OrderedTick<>("water", water, 105, TickPriority.NORMAL, 0));
            scheduler.scheduleTick(new OrderedTick<>("water", water, 101, TickPriority.EXTREMELY_HIGH, 1));
        });
        NbtList nbt = scheduler.toNbt(800, value -> value);
        assertEquals(2, scheduler.getTickCount());
        assertTrue(scheduler.isQueued(water, "water"));
        assertEquals(-7, nbt.getCompound(0).getInt("t"), "existing relative entries retain their exact delay");
        assertEquals(5, nbt.getCompound(1).getInt("t"), "the native pending callback has not activated or aged");
        assertEquals(TickPriority.NORMAL.getIndex(), nbt.getCompound(1).getInt("p"), "native first-wins membership still applies");

        var restored = ChunkTickScheduler.create(nbt, name -> Optional.of(name.intern()), new ChunkPos(0, 0));
        logical(restored);
        GenerationOrdering.postProcessing(900, () -> restored.scheduleTick(
                new OrderedTick<>("lava", new BlockPos(3, 60, 1), 907, TickPriority.NORMAL, 2)));
        restored.disable(1000);
        assertEquals(993, restored.pollNextTick().triggerTick());
        assertEquals(1005, restored.pollNextTick().triggerTick());
        assertEquals(1007, restored.pollNextTick().triggerTick(), "loaded immutable pending lists accept later native callbacks");
        assertNull(restored.pollNextTick());
    }

    @Test void activatedAndOrdinaryCallbacksKeepTheirAbsoluteDeadlines() {
        var activated = new ChunkTickScheduler<String>(List.of());
        logical(activated); activated.disable(100);
        var ordinary = new ChunkTickScheduler<String>(List.of());
        logical(ordinary);
        var tick = new OrderedTick<>("water", new BlockPos(1, 60, 1), 105, TickPriority.NORMAL, 0);
        GenerationOrdering.postProcessing(100, () -> activated.scheduleTick(tick));
        ordinary.scheduleTick(tick);
        for (var scheduler : List.of(activated, ordinary)) {
            assertEquals(-55, scheduler.toNbt(160, value -> value).getCompound(0).getInt("t"));
            scheduler.disable(160);
            assertEquals(105, scheduler.pollNextTick().triggerTick(), "established and out-of-scope queues must not be reset");
        }
    }

    @SuppressWarnings("unchecked")
    private static <T> LogicalTickScheduler<T> logical(ChunkTickScheduler<T> scheduler) {
        LogicalTickScheduler<T> logical = (LogicalTickScheduler<T>)(Object)scheduler;
        logical.unbound$logical();
        return logical;
    }

    private static <T> List<String> drain(ChunkTickScheduler<T> scheduler) {
        var result = new ArrayList<String>();
        for (OrderedTick<T> tick; (tick = scheduler.pollNextTick()) != null;)
            result.add(tick.type() + " " + tick.pos() + " " + tick.triggerTick() + " " + tick.priority());
        return result;
    }
}
