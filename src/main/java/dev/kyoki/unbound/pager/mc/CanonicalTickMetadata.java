package dev.kyoki.unbound.pager.mc;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.registry.Registries;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.tick.ChunkTickScheduler;
import net.minecraft.world.tick.OrderedTick;
import net.minecraft.world.tick.SerializableTickScheduler;
import net.minecraft.world.tick.Tick;

/** Native queue identity retained while canonical sections saved at different times are assembled. */
public final class CanonicalTickMetadata {
    public static final String DEADLINE = "unbound_deadline";
    public static final String ORDER = "unbound_sub_tick_order";
    public static final String PENDING = "unbound_pending_order";
    public static final String STORAGE_FRAME = "unbound_storage_frame";
    private CanonicalTickMetadata() { }

    private record Identity<T>(T type, BlockPos pos) { }
    private record Stamp(Long deadline, long order) { }

    private static boolean assigned(Object scheduler) {
        return scheduler instanceof CanonicalTickScheduler<?> tracked && tracked.unbound$hasAssignedTicks();
    }

    public static void capture(Chunk chunk, NbtCompound serialized, boolean sections) {
        // A read-only WrapperProtoChunk serializes the real WorldChunk pair.
        // Section assembly needs both queues. In slab saves, a gameplay
        // block tick cannot give an unrelated generated fluid a deadline
        // (and vice versa). Check each scheduler independently.
        var schedulers = chunk.getTickSchedulers();
        if (sections || assigned(schedulers.blocks()))
            annotate(schedulers.blocks(), serialized.getList("block_ticks", NbtElement.COMPOUND_TYPE),
                    block -> Registries.BLOCK.getId(block).toString());
        if (sections || assigned(schedulers.fluids()))
            annotate(schedulers.fluids(), serialized.getList("fluid_ticks", NbtElement.COMPOUND_TYPE),
                    fluid -> Registries.FLUID.getId(fluid).toString());
    }

    public static <T> void annotate(SerializableTickScheduler<T> scheduler, NbtList entries, Function<T, String> names) {
        if (entries.isEmpty() && scheduler instanceof ChunkTickScheduler<T> live && live.getTickCount() == 0
                && ((CanonicalTickScheduler<T>)(Object)live).unbound$canonicalTicks() == null) return;
        var retained = new HashMap<EntryKey, Stamp>();
        if (scheduler instanceof ChunkTickScheduler<T> live) {
            // FULL chunks can be saved again before disable() activates their pending native
            // list. Their authoritative stamps still belong to this scheduler attachment.
            var saved = ((CanonicalTickScheduler<T>)(Object)live).unbound$canonicalTicks();
            if (saved != null) saved.copyStamps(retained, names);
            live.getQueueAsStream().forEach(tick -> retained.put(new EntryKey(names.apply(tick.type()), tick.pos()), new Stamp(tick.triggerTick(), tick.subTickOrder())));
        }
        long firstRetained = 0;
        for (var stamp : retained.values()) firstRetained = Math.min(firstRetained, stamp.order());
        // Every retained identity must be consumed exactly once below. Only
        // the remaining entries need new relative orders before the first.
        long fresh = (long)entries.size() - retained.size();
        if (fresh < 0) throw new IllegalStateException("Serialized tick list omitted an authoritative native queued tick");
        long pendingOrder = Math.subtractExact(firstRetained, fresh);
        for (int i = 0; i < entries.size(); i++) {
            var entry = entries.getCompound(i);
            var stamp = retained.isEmpty() ? null : retained.remove(new EntryKey(entry));
            if (stamp == null || stamp.deadline() == null) {
                entry.remove(DEADLINE); entry.remove(ORDER);
                entry.putLong(PENDING, stamp == null ? pendingOrder++ : stamp.order());
            } else {
                entry.remove(PENDING);
                entry.putLong(DEADLINE, stamp.deadline()); entry.putLong(ORDER, stamp.order());
            }
        }
        if (!retained.isEmpty()) throw new IllegalStateException("Serialized tick list omitted an authoritative native queued tick");
    }

    private record EntryKey(String type, int x, int y, int z) {
        EntryKey(String type, BlockPos pos) { this(type, pos.getX(), pos.getY(), pos.getZ()); }
        EntryKey(NbtCompound nbt) { this(nbt.getString("i"), nbt.getInt("x"), nbt.getInt("y"), nbt.getInt("z")); }
    }

    public interface OrderFloor {
        void unbound$resumeTickOrder(long next);
    }

    /** Called at native scheduler registration on the server thread, never the decode worker.
     * Slabs may already have unpacked their queue at LastUpdate. Sections can still be pending. */
    public static long nextOrder(ChunkTickScheduler<?> scheduler) {
        long last = -1;
        var saved = ((CanonicalTickScheduler<?>)(Object)scheduler).unbound$canonicalTicks();
        if (saved != null) for (var stamp : saved.stamps.values())
            if (stamp.deadline() != null) last = Math.max(last, stamp.order());
        if (scheduler.peekNextTick() != null)
            last = Math.max(last, scheduler.getQueueAsStream().mapToLong(OrderedTick::subTickOrder).max().orElse(-1));
        return Math.incrementExact(last);
    }

    /** Metadata is consumed by the scheduler, before native activation assigns fresh tie ordering. */
    public static <T> Saved<T> read(NbtList entries, Function<String, Optional<T>> types, ChunkPos chunk) {
        var stamps = new HashMap<Identity<T>, Stamp>();
        for (int i = 0; i < entries.size(); i++) {
            var entry = entries.getCompound(i);
            var pos = new BlockPos(entry.getInt("x"), entry.getInt("y"), entry.getInt("z"));
            if (ChunkPos.toLong(pos) != chunk.toLong()) continue;
            var type = types.apply(entry.getString("i"));
            if (type.isEmpty()) continue;
            boolean assigned = entry.contains(DEADLINE, NbtElement.LONG_TYPE) && entry.contains(ORDER, NbtElement.LONG_TYPE);
            boolean pending = entry.contains(PENDING, NbtElement.LONG_TYPE);
            if (!assigned && !pending) continue; // Ordinary native/legacy files retain vanilla activation.
            if (assigned && pending) throw new IllegalArgumentException("A canonical tick cannot be assigned and pending");
            var previous = stamps.put(new Identity<>(type.get(), pos), new Stamp(assigned ? entry.getLong(DEADLINE) : null,
                    entry.getLong(assigned ? ORDER : PENDING)));
            if (previous != null) throw new IllegalArgumentException("Duplicate canonical tick identity");
        }
        return new Saved<>(Map.copyOf(stamps));
    }

    public static final class Saved<T> {
        private final Map<Identity<T>, Stamp> stamps;
        private Saved(Map<Identity<T>, Stamp> stamps) { this.stamps = stamps; }
        public boolean isEmpty() { return stamps.isEmpty(); }
        private void copyStamps(Map<EntryKey, Stamp> target, Function<T, String> names) {
            for (var entry : stamps.entrySet()) target.put(new EntryKey(names.apply(entry.getKey().type()), entry.getKey().pos()), entry.getValue());
        }
        public void activate(List<Tick<T>> pending, long time, Consumer<OrderedTick<T>> queue) {
            long nativeOrder = -pending.size();
            for (var tick : pending) {
                var stamp = stamps.get(new Identity<>(tick.type(), tick.pos()));
                if (stamp == null) queue.accept(tick.createOrderedTick(time, nativeOrder));
                else if (stamp.deadline() == null) queue.accept(tick.createOrderedTick(time, stamp.order()));
                else queue.accept(new OrderedTick<>(tick.type(), tick.pos(), stamp.deadline(), tick.priority(), stamp.order()));
                nativeOrder++;
            }
        }
    }
}
