package dev.kyoki.unbound.gameplay;

import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.frame.RebaseEngine;
import dev.kyoki.unbound.state.LogicalBlockAnchors;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.village.raid.Raid;

/** Raid objects retain their native identity; their two absolute slots use the shared exact registry. */
public final class LogicalRaidAnchors {
    public static final String TAG = "unbound_raid_anchors";
    public static final String CENTER = "center", SPAWN = "ravager_spawn";
    private LogicalRaidAnchors() { }

    public interface Access {
        State unbound$raidAnchors();
        ServerWorld unbound$raidWorld();
        BlockPos unbound$raidCenter();
        void unbound$raidCenter(BlockPos position);
        Optional<BlockPos> unbound$raidSpawn();
        void unbound$raidSpawn(Optional<BlockPos> position);
        boolean unbound$raidVisible();
        void unbound$raidVisible(boolean visible);
    }

    /** Exposed to the live transaction without replacing the RaidManager map or its values. */
    public static void projectAll(Collection<Raid> raids) { raids.forEach(raid -> prepare((Access)raid)); }

    public static Collection<Raid> visible(Collection<Raid> raids) {
        return raids.stream().filter(raid -> prepare((Access)raid)).toList();
    }

    public static void created(Access raid) {
        if (!enabled(raid)) return;
        FrameState frame = frame(raid);
        if (frame == null) throw new IllegalStateException("Cannot create a logical raid before its authoritative frame is ready");
        raid.unbound$raidCenter(raid.unbound$raidCenter().toImmutable());
        raid.unbound$raidAnchors().store(GameplayAddressPersistence.store(raid.unbound$raidWorld().getServer()));
        raid.unbound$raidAnchors().created(frame, positions(raid));
    }

    public static void loaded(Access raid, NbtCompound saved) {
        if (!enabled(raid)) return;
        var state = raid.unbound$raidAnchors(); state.store(GameplayAddressPersistence.store(raid.unbound$raidWorld().getServer()));
        state.read(saved); // No current frame is needed to retain a durable logical descriptor.
    }

    public static boolean prepare(Access raid) {
        if (!enabled(raid)) return true;
        var state = raid.unbound$raidAnchors();
        var projected = state.project(frame(raid), raid.unbound$raidWorld().getBottomY(), raid.unbound$raidWorld().getTopY(), positions(raid));
        if (projected.isEmpty()) {
            state.suspend(raid.unbound$raidVisible()); raid.unbound$raidVisible(false); return false;
        }
        raid.unbound$raidCenter(projected.get().get(CENTER));
        raid.unbound$raidSpawn(Optional.ofNullable(projected.get().get(SPAWN)));
        if (state.suspended) { raid.unbound$raidVisible(state.visibleBeforeSuspend); state.suspended = false; }
        return true;
    }

    public static void updated(Access raid) {
        if (enabled(raid)) raid.unbound$raidAnchors().observe(positions(raid));
    }

    public static void write(Access raid, NbtCompound saved) {
        if (!enabled(raid)) return;
        updated(raid); raid.unbound$raidAnchors().write(saved);
    }

    private static boolean enabled(Access raid) {
        return raid.unbound$raidWorld() != null && RebaseEngine.isUnbound(raid.unbound$raidWorld().getRegistryKey());
    }
    private static FrameState frame(Access raid) {
        var world = raid.unbound$raidWorld(); var live = RebaseEngine.of(world.getServer()).frameOf(world);
        return live == null ? null : live.state();
    }
    private static Map<String, BlockPos> positions(Access raid) {
        var positions = new LinkedHashMap<String, BlockPos>(); positions.put(CENTER, raid.unbound$raidCenter());
        raid.unbound$raidSpawn().ifPresent(position -> positions.put(SPAWN, position)); return positions;
    }

    /** Testable owner state; missing historical metadata remains suspended and is never rebound. */
    public static final class State {
        private final LogicalBlockAnchors slots = new LogicalBlockAnchors();
        private boolean suspended, visibleBeforeSuspend;
        private NbtCompound unknown;

        public void store(PagedValueStore store) { slots.store(store); }
        public void created(FrameState frame, Map<String, BlockPos> positions) { slots.capture(frame, positions); unknown = null; }
        public void observe(Map<String, BlockPos> positions) { slots.observe(positions); }
        public Optional<Map<String, BlockPos>> project(FrameState frame, int bottom, int top, Map<String, BlockPos> positions) {
            slots.observe(positions);
            return slots.contains(CENTER) ? slots.project(frame, bottom, top) : Optional.empty();
        }
        public void read(NbtCompound root) {
            if (!root.contains(TAG, NbtElement.COMPOUND_TYPE)) return;
            NbtCompound saved = root.getCompound(TAG);
            if (saved.getInt("format") != 1 || !saved.contains("slots", NbtElement.COMPOUND_TYPE)
                    || !saved.getCompound("slots").contains(CENTER, NbtElement.BYTE_ARRAY_TYPE)
                    || !List.of(CENTER, SPAWN).containsAll(saved.getCompound("slots").getKeys())) {
                unknown = saved.copy(); return;
            }
            slots.read(saved);
        }
        public void write(NbtCompound root) {
            if (slots.bound()) root.put(TAG, slots.write());
            else if (unknown != null) root.put(TAG, unknown.copy());
        }
        public boolean trusted() { return slots.bound(); }
        public dev.kyoki.unbound.spatial.GameplayPosition address(String slot) { return slots.address(slot); }
        private void suspend(boolean visible) {
            if (!suspended) { suspended = true; visibleBeforeSuspend = visible; }
        }
    }
}
