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
