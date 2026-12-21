package dev.kyoki.unbound.gameplay;

import dev.kyoki.unbound.spatial.ExactInteger;
import java.util.Arrays;
import net.minecraft.item.map.MapState;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;

/** One inclusive Y ceiling, in blocks relative to the exact slice captured by this map. */
public final class MapAltitude {
    public static final int MIN = -2032, BASE = 60, DEFAULT = 200, MAX = 2031;
    public static final int TRACK = Integer.MIN_VALUE;
    public static final int STEP = DEFAULT - BASE;
    private static final String HEIGHT = "unbound_map_height";
    private static final String LAYERS = "unbound_map_layers";
    private int height = DEFAULT;
    private int offset, bottom;
    private boolean tracking;
    private NbtCompound layers;

    public boolean tracking() { return tracking; }
    public static int lower(int selected, int min) { return selected >= BASE ? BASE : Math.max(min, selected - STEP); }
    public static int first(int height, int min, int max) {
        if (height < BASE) return Math.max(min, BASE + Math.floorDiv(height - BASE, STEP) * STEP);
        int page = Math.max(0, (height - BASE - 1) / STEP);
        return Math.max(BASE, Math.min(BASE + page * STEP, max - STEP));
    }

    public int height() { return height; }
    public int floor() { return offset + lower(height, bottom); }
    public int limit(int top) { return Math.max(floor(), Math.min(top, offset + height)); }

    public int holderHeight(int physical, int min, int top) {
        return Math.max(min, Math.min(top - 1, physical - offset));
    }

    public boolean accepts(int selected, int min, int top) {
        return selected >= Math.max(min, MIN) && selected <= Math.min(top - 1, MAX)
                && offset + lower(selected, min) >= min && offset + selected < top;
    }

    /** Never sample the same physical column in a different logical slice. */
    public boolean project(ExactInteger captured, ExactInteger live, int bottom, int top) {
        try {
            this.bottom = bottom;
            offset = captured.boundedDifference(live, bottom - lower(height, bottom), top - 1 - height);
            return true;
        } catch (ArithmeticException outside) {
            return false;
        }
    }

    public void read(NbtCompound nbt) {
        int saved = nbt.getInt(HEIGHT);
        height = nbt.contains(HEIGHT, NbtElement.INT_TYPE) && saved >= MIN && saved <= MAX ? saved : DEFAULT;
        tracking = nbt.getBoolean("unbound_map_tracking");
        layers = nbt.contains(LAYERS, NbtElement.COMPOUND_TYPE) ? nbt.getCompound(LAYERS).copy() : null;
    }

    public void write(NbtCompound nbt) {
        if (tracking) nbt.putBoolean("unbound_map_tracking", true);
        if (height != DEFAULT) nbt.putInt(HEIGHT, height);
        if (layers != null && !layers.isEmpty()) nbt.put(LAYERS, layers.copy());
    }

    /** A locked copy already has the visible colors. A zoomed chart starts with new geometry. */
    public void inherit(MapAltitude source) { height = source.height; }

    /** Save visited colors by ceiling, never on drag. Reuse vanilla's dirty rectangle and packet path. */
    boolean select(MapState state, int next, boolean follow) {
        if (state.locked || next < MIN || next > MAX) return false;
        if (tracking == follow && (follow || height == next)) {
            if (height != next) {
                height = next;
                state.markDirty();
            }
            return true;
        }
        if (layers == null) layers = new NbtCompound();
        String key = follow ? "follow" : Integer.toString(next);
        byte[] restored = layers.getByteArray(key);
        if (restored.length != 0 && restored.length != state.colors.length) return false;
        for (byte color : state.colors) {
            if (color != 0) {
                layers.putByteArray(tracking ? "follow" : Integer.toString(height), state.colors.clone());
                break;
            }
        }
        layers.remove(key);
        tracking = follow;
        height = next;
        if (restored.length == 0) Arrays.fill(state.colors, (byte)0);
        else System.arraycopy(restored, 0, state.colors, 0, restored.length);
        state.setColor(0, 0, state.colors[0]);
        state.setColor(127, 127, state.colors[state.colors.length - 1]);
        return true;
    }
}
