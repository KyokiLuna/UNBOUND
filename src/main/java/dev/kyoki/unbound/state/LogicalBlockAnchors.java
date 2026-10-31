package dev.kyoki.unbound.state;

import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.gameplay.DeferredGameplayAddress;
import dev.kyoki.unbound.gameplay.PagedValueStore;
import dev.kyoki.unbound.spatial.GameplayPosition;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.util.math.BlockPos;

/** Named native block-position slots share exact ownership, projection and paged persistence. */
public final class LogicalBlockAnchors {
    private final Map<String, DeferredGameplayAddress> slots = new LinkedHashMap<>();
    private PagedValueStore store;
    private FrameState physicalFrame;
    private Map<String, BlockPos> observed = Map.of();
    private boolean bound;

    public void store(PagedValueStore store) {
        this.store = store;
        slots.values().forEach(slot -> slot.store(store));
    }

    /** Only a native creation in an explicitly known frame establishes new authority. */
    public void capture(FrameState frame, Map<String, BlockPos> positions) {
        slots.clear(); bound = true; physicalFrame = frame; observed = Map.of();
        observe(positions);
    }

    /** Native mutations belong to the last successfully installed physical view, never a new frame. */
    public void observe(Map<String, BlockPos> positions) {
        if (!bound || physicalFrame == null || observed.equals(positions)) return;
        slots.keySet().removeIf(key -> !positions.containsKey(key));
        positions.forEach((key, position) -> {
            if (position.equals(observed.get(key))) return;
            var slot = slots.computeIfAbsent(key, ignored -> { var value = new DeferredGameplayAddress(); value.store(store); return value; });
            slot.value(physicalFrame.capture(position.getX(), position.getY(), position.getZ()));
        });
        observed = immutable(positions);
    }

    /** All registered slots must fit; an unavailable slot is never substituted with a reused local one. */
    public Optional<Map<String, BlockPos>> project(FrameState frame, int bottomY, int topY) {
        if (!bound || frame == null) return Optional.empty();
        var projected = new LinkedHashMap<String, BlockPos>();
        try {
            for (var entry : slots.entrySet()) {
                GameplayPosition logical = entry.getValue().value();
                if (logical == null || !logical.space().equals(frame.space())
                        || logical.x().fraction().signum() != 0 || logical.y().fraction().signum() != 0
                        || logical.z().fraction().signum() != 0) return Optional.empty();
                var local = frame.project(logical);
                BlockPos position = BlockPos.ofFloored(local.x(), local.y(), local.z());
                if (position.getY() < bottomY || position.getY() >= topY) return Optional.empty();
                projected.put(entry.getKey(), position);
            }
        } catch (IllegalArgumentException outside) { return Optional.empty(); }
        physicalFrame = frame; observed = immutable(projected);
        return Optional.of(observed);
    }

    public boolean bound() { return bound; }
    public boolean contains(String key) { return slots.containsKey(key); }
    public GameplayPosition address(String key) { var slot = slots.get(key); return slot == null ? null : slot.value(); }

    public NbtCompound write() {
        if (!bound) throw new IllegalStateException("Unknown native anchors cannot be assigned a guessed frame");
        var result = new NbtCompound(); result.putInt("format", 1);
        var entries = new NbtCompound();
        slots.forEach((key, slot) -> entries.putByteArray(key, slot.save()));
        result.put("slots", entries); return result;
    }

    public void read(NbtCompound saved) {
        if (saved.getInt("format") != 1 || !saved.contains("slots", NbtElement.COMPOUND_TYPE))
            throw new IllegalArgumentException("Unknown logical block-anchor format");
        var entries = saved.getCompound("slots"); var decoded = new LinkedHashMap<String, DeferredGameplayAddress>();
        for (String key : entries.getKeys()) {
            if (!entries.contains(key, NbtElement.BYTE_ARRAY_TYPE)) throw new IllegalArgumentException("Invalid logical block-anchor slot");
            var slot = new DeferredGameplayAddress(); slot.store(store); slot.load(entries.getByteArray(key)); decoded.put(key, slot);
        }
        slots.clear(); slots.putAll(decoded); bound = true; physicalFrame = null; observed = Map.of();
    }

    private static Map<String, BlockPos> immutable(Map<String, BlockPos> positions) {
        var result = new LinkedHashMap<String, BlockPos>(); positions.forEach((key, value) -> result.put(key, value.toImmutable()));
        return java.util.Collections.unmodifiableMap(result);
    }
}
