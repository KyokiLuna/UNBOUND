package dev.kyoki.unbound.worldgen;

import com.google.common.collect.ImmutableList;
import java.util.Iterator;
import java.util.List;
import java.util.NoSuchElementException;
import net.minecraft.world.gen.feature.OreFeatureConfig.Target;

/** Diagnostic only. Borrowed for a single native vein. The target loop is sequential even if a rule generates a nested vein. */
public final class OreTargetCursor implements Iterator<Target> {
    private static final Class<?> ONE = ImmutableList.of(0).getClass();
    private static final Class<?> PAIR = ImmutableList.of(0, 1).getClass();
    private final List<Target> targets;
    private int index;

    private OreTargetCursor(List<Target> targets) { this.targets = targets; }

    public static OreTargetCursor start(List<Target> targets) {
        Class<?> type = targets.getClass();
        if (type != ONE && type != PAIR) return null;
        int count = targets.size();
        return count == 1 || count == 2 ? new OreTargetCursor(targets) : null;
    }

    public boolean owns(List<Target> list) { return targets == list; }
    public OreTargetCursor reset() { index = 0; return this; }
    @Override public boolean hasNext() { return index < targets.size(); }
    @Override public Target next() {
        if (!hasNext()) throw new NoSuchElementException();
        return targets.get(index++);
    }
}
