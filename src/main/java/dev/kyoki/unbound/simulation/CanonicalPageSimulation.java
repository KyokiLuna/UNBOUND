package dev.kyoki.unbound.simulation;

import dev.kyoki.unbound.pager.mc.CanonicalTickMetadata;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.world.GameRules;
import net.minecraft.world.chunk.WorldChunk;
import net.minecraft.world.tick.TickPriority;

/** Each authoritative section keeps its own simulation clock as pages enter or leave a native column. */
public final class CanonicalPageSimulation {
    public static final String PAGES_TAG = "unbound_page_simulation";
    public record Clock(long time, int speed) { }
    public interface Tracked {
        State unbound$pageSimulation();
        void unbound$pageSimulation(State state);
    }
    public static final class State {
        private final Map<Integer, Clock> clocks;
        private boolean pending;
        State(Map<Integer, Clock> clocks, boolean pending) { this.clocks = new HashMap<>(clocks); this.pending = pending; }
    }
    private CanonicalPageSimulation() { }

    /** Attach deferred native activation work; fresh pages never inherit a saved neighbour's age. */
    public static void prepare(NbtCompound merged, Map<Integer, NbtCompound> metadata, boolean normalizeUnactivatedPending) {
        var clocks = new HashMap<Integer, Clock>();
        for (var entry : metadata.entrySet()) {
            var nbt = entry.getValue();
            if (nbt.contains(SimulationCatchUp.TIME_TAG, NbtElement.LONG_TYPE))
                clocks.put(entry.getKey(), new Clock(nbt.getLong(SimulationCatchUp.TIME_TAG), Math.max(0, nbt.getInt(SimulationCatchUp.SPEED_TAG))));
        }
        write(merged, clocks);
        if (normalizeUnactivatedPending) {
            normalizePending(merged.getList("block_ticks", NbtElement.COMPOUND_TYPE));
            normalizePending(merged.getList("fluid_ticks", NbtElement.COMPOUND_TYPE));
        }
    }

    /** Clock fields only; callers keep their independently captured LastUpdate and other page metadata. */
    public static NbtCompound sectionMetadata(NbtCompound root, int sectionY) {
        var result = new NbtCompound();
        if (root.contains(PAGES_TAG, NbtElement.LIST_TYPE)) {
            for (NbtElement value : root.getList(PAGES_TAG, NbtElement.COMPOUND_TYPE)) {
                var entry = (NbtCompound)value;
                if (entry.getInt("section") == sectionY) {
                    if (entry.contains("time", NbtElement.LONG_TYPE)) result.putLong(SimulationCatchUp.TIME_TAG, entry.getLong("time"));
                    if (entry.contains("speed", NbtElement.INT_TYPE)) result.putInt(SimulationCatchUp.SPEED_TAG, entry.getInt("speed"));
                    break;
                }
            }
        } else {
            if (root.contains(SimulationCatchUp.TIME_TAG, NbtElement.LONG_TYPE)) result.putLong(SimulationCatchUp.TIME_TAG, root.getLong(SimulationCatchUp.TIME_TAG));
            if (root.contains(SimulationCatchUp.SPEED_TAG, NbtElement.INT_TYPE)) result.putInt(SimulationCatchUp.SPEED_TAG, root.getInt(SimulationCatchUp.SPEED_TAG));
        }
        return result;
    }

    public static boolean restored(WorldChunk chunk, NbtCompound root) {
        if (!root.contains(PAGES_TAG, NbtElement.LIST_TYPE)) return false;
        var clocks = new HashMap<Integer, Clock>();
        for (int section = chunk.getBottomSectionCoord(); section < chunk.getTopSectionCoord(); section++) {
            var metadata = sectionMetadata(root, section);
            if (metadata.contains(SimulationCatchUp.TIME_TAG, NbtElement.LONG_TYPE))
                clocks.put(section, new Clock(metadata.getLong(SimulationCatchUp.TIME_TAG), Math.max(0, metadata.getInt(SimulationCatchUp.SPEED_TAG))));
        }
        ((Tracked)chunk).unbound$pageSimulation(new State(clocks, true));
        return true;
    }

    public static boolean serialized(WorldChunk chunk, NbtCompound root) {
        var state = ((Tracked)chunk).unbound$pageSimulation();
        if (state == null) return false;
        write(root, state.clocks);
        return true;
    }

    public static boolean simulated(WorldChunk chunk, long time, int speed) {
        var state = ((Tracked)chunk).unbound$pageSimulation();
        if (state == null) return false;
        var clock = new Clock(time, Math.max(0, speed));
        for (int section = chunk.getBottomSectionCoord(); section < chunk.getTopSectionCoord(); section++)
            state.clocks.put(section, clock);
        state.pending = false;
        return true;
    }

    /** Runs in the real admitted world before native schedulers and BE tickers activate. */
    public static boolean activate(ServerWorld world, WorldChunk chunk, long now) {
        var state = ((Tracked)chunk).unbound$pageSimulation();
        if (state == null) return false;
        if (!state.pending) return true;
        var previous = Map.copyOf(state.clocks);
        simulated(chunk, now, world.getGameRules().getInt(GameRules.RANDOM_TICK_SPEED));
        for (var entity : new ArrayList<>(chunk.getBlockEntities().values())) {
            if (!(entity instanceof AbstractFurnaceBlockEntity furnace)) continue;
            var clock = previous.get(Math.floorDiv(entity.getPos().getY(), 16));
            if (clock != null) FurnaceCatchUp.advance(world, furnace, CatchUpTiming.elapsed(clock.time(), now));
        }
        for (int index = 0; index < chunk.getSectionArray().length; index++) {
            var clock = previous.get(chunk.sectionIndexToCoord(index));
            if (clock != null) PlantCatchUp.advanceSection(world, chunk, index, CatchUpTiming.elapsed(clock.time(), now), clock.speed());
        }
        chunk.setNeedsSaving(true);
        return true;
    }

    public static boolean pending(WorldChunk chunk) {
        var state = ((Tracked)chunk).unbound$pageSimulation();
        return state != null && state.pending;
    }

    public static boolean hasClock(WorldChunk chunk) {
        var state = ((Tracked)chunk).unbound$pageSimulation();
        return state != null && !state.clocks.isEmpty();
    }

    private static void write(NbtCompound root, Map<Integer, Clock> clocks) {
        var list = new NbtList();
        clocks.entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(entry -> {
            var value = new NbtCompound(); value.putInt("section", entry.getKey());
            value.putLong("time", entry.getValue().time()); value.putInt("speed", entry.getValue().speed()); list.add(value);
        });
        root.remove(SimulationCatchUp.TIME_TAG); root.remove(SimulationCatchUp.SPEED_TAG); root.put(PAGES_TAG, list);
    }

    /** D24 applies only before a generated queue has ever acquired an authoritative native deadline/order. */
    private static void normalizePending(NbtList ticks) {
        var pending = new ArrayList<NbtCompound>();
        long firstAssigned = 0;
        for (NbtElement value : ticks) {
            var entry = (NbtCompound)value;
            if (entry.contains(CanonicalTickMetadata.PENDING, NbtElement.LONG_TYPE)) pending.add(entry);
            else if (entry.contains(CanonicalTickMetadata.DEADLINE, NbtElement.LONG_TYPE)
                    && entry.contains(CanonicalTickMetadata.ORDER, NbtElement.LONG_TYPE))
                firstAssigned = Math.min(firstAssigned, entry.getLong(CanonicalTickMetadata.ORDER));
        }
        pending.sort(Comparator.<NbtCompound>comparingInt(entry -> entry.getInt("t"))
                .thenComparing(entry -> TickPriority.byIndex(entry.getInt("p"))).thenComparing(entry -> entry.getString("i"))
                .thenComparingInt(entry -> entry.getInt("x")).thenComparingInt(entry -> entry.getInt("y")).thenComparingInt(entry -> entry.getInt("z")));
        // Already activated native queues can retain negative orders too. New generated
        // callbacks need distinct orders without changing any assigned queue identity.
        long order = Math.subtractExact(firstAssigned, (long)pending.size());
        for (var entry : pending) entry.putLong(CanonicalTickMetadata.PENDING, order++);
    }
}
