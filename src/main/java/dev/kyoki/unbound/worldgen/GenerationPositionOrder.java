package dev.kyoki.unbound.worldgen;

import java.util.Comparator;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Objects;
import java.util.Set;
import java.util.Spliterator;
import java.util.TreeSet;
import net.minecraft.util.math.BlockPos;

/** Translation-invariant traversal for source-reviewed native feature position sets. */
public final class GenerationPositionOrder {
    private GenerationPositionOrder() { }

    public static HashSet<BlockPos> positions() {
        return GenerationContext.current() == null ? new HashSet<>() : new Positions();
    }

    /** Both vegetation patch implementations pass their selected ground set through the inherited native loop. */
    public static Set<BlockPos> canonical(Set<BlockPos> input) {
        if (GenerationContext.current() == null || input instanceof Positions) return input;
        Positions ordered = new Positions(); ordered.addAll(input); return ordered;
    }

    private enum Order implements Comparator<BlockPos> {
        INSTANCE;
        @Override public int compare(BlockPos a, BlockPos b) {
            int c = Integer.compare(a.getX(), b.getX());
            if (c == 0) c = Integer.compare(a.getY(), b.getY());
            return c == 0 ? Integer.compare(a.getZ(), b.getZ()) : c;
        }
    }

    /**
     * Guava's allocation descriptor returns HashSet, so the native hook must retain that concrete type.
     * The ordinary hash membership index stays intact; a tree index supplies ordered traversal in O(log n)
     * per add/remove, including iterator.remove used by TreeFeature's distance buckets. No per-pop sort occurs.
     */
    private static final class Positions extends HashSet<BlockPos> {
        private static final long serialVersionUID = 1L;
        private final TreeSet<BlockPos> ordered = new TreeSet<>(Order.INSTANCE);

        @Override public boolean add(BlockPos pos) {
            Objects.requireNonNull(pos, "tree position");
            if (!super.add(pos)) return false;
            ordered.add(pos); return true;
        }
        @Override public boolean remove(Object pos) {
            if (!super.remove(pos)) return false;
            ordered.remove(pos); return true;
        }
        @Override public void clear() { super.clear(); ordered.clear(); }
        @Override public Iterator<BlockPos> iterator() {
            Iterator<BlockPos> iterator = ordered.iterator();
            return new Iterator<>() {
                private BlockPos current;
                public boolean hasNext() { return iterator.hasNext(); }
                public BlockPos next() { current = iterator.next(); return current; }
                public void remove() { iterator.remove(); removeHashEntry(current); }
            };
        }
        private void removeHashEntry(BlockPos pos) { super.remove(pos); }
        // Fastutil's ObjectArrayList(Collection) uses toArray, bypassing HashSet.iterator.
        @Override public Object[] toArray() { return ordered.toArray(); }
        @Override public <T> T[] toArray(T[] target) { return ordered.toArray(target); }
        @Override public Spliterator<BlockPos> spliterator() { return ordered.spliterator(); }
        @Override public Object clone() { Positions copy = new Positions(); copy.addAll(this); return copy; }
    }
}
