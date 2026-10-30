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
    private GenerationOrdering() { }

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
