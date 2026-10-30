package dev.kyoki.unbound.worldgen;

import it.unimi.dsi.fastutil.shorts.ShortList;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Queue;
import java.util.function.Function;
import net.minecraft.nbt.NbtList;
import net.minecraft.world.tick.OrderedTick;
import net.minecraft.world.tick.Tick;

/** A canonical first activation order for freshly generated state, rather than physical task completion order. */
public final class GenerationOrdering {
    private static final ThreadLocal<Long> POST_PROCESSING_TIME = new ThreadLocal<>();
    private GenerationOrdering() { }

    public static boolean inPostProcessing() { return POST_PROCESSING_TIME.get() != null; }

    /** A generation callback's unactivated recipients retain native relative delays until their own activation. */
    public static void postProcessing(long time, Runnable action) {
        Long previous = POST_PROCESSING_TIME.get();
        POST_PROCESSING_TIME.set(time);
        try { action.run(); }
        finally { if (previous == null) POST_PROCESSING_TIME.remove(); else POST_PROCESSING_TIME.set(previous); }
    }

    /** Conversion is checked before the scheduler changes its native first-wins membership set. */
    public static <T> Tick<T> relativePostProcessingTick(OrderedTick<T> tick) {
        Long time = POST_PROCESSING_TIME.get();
        return time == null ? null : new Tick<>(tick.type(), tick.pos(),
                Math.toIntExact(Math.subtractExact(tick.triggerTick(), time)), tick.priority());
    }

    public static <T> List<Tick<T>> freshTicks(List<Tick<T>> pending, Function<T, String> names) {
        if (pending == null) return null;
        var sorted = new ArrayList<>(pending);
        sorted.sort(Comparator.<Tick<T>>comparingInt(Tick::delay).thenComparing(Tick::priority)
                .thenComparing(tick -> names.apply(tick.type())).thenComparingInt(tick -> tick.pos().getX())
                .thenComparingInt(tick -> tick.pos().getY()).thenComparingInt(tick -> tick.pos().getZ()));
        return sorted;
    }

    public static void postProcessing(ShortList[] sections) {
        for (ShortList section : sections) {
            if (section == null || section.size() < 2) continue;
            short[] positions = section.toShortArray();
            Arrays.sort(positions);
            section.clear();
            for (short position : positions) section.add(position);
        }
    }

    /** A saved FULL chunk can still carry generation updates that have never been activated. */
    public static boolean hasPending(ShortList[] sections) {
        for (ShortList section : sections) if (section != null && !section.isEmpty()) return true;
        return false;
    }

    /** PriorityQueue's iterator is heap-array order. Persist execution order so reload does not invent a different tie order. */
    public static <T> NbtList serialize(long time, Function<T, String> names, List<Tick<T>> pending, Queue<OrderedTick<T>> queue) {
        NbtList nbt = new NbtList();
        if (pending != null) for (Tick<T> tick : pending) nbt.add(tick.toNbt(names));
        queue.stream().sorted(OrderedTick.TRIGGER_TICK_COMPARATOR).forEach(tick -> nbt.add(Tick.orderedTickToNbt(tick, names, time)));
        return nbt;
    }
}
