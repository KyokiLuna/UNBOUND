package dev.kyoki.unbound.pager.mc;

import net.minecraft.world.chunk.light.ChunkSkyLight;
import net.minecraft.world.chunk.Chunk;

/** A checked local floor supplied by an excluded owner; live in-window roofs remain natively editable. */
public final class NativeSkyCutoff {
    private NativeSkyCutoff() { }
    public interface Tracked extends CanonicalSkyDomain.Tracked {
        int[] unbound$externalSkyFloors();
        void unbound$externalSkyFloors(int[] values);
    }
    public static void install(ChunkSkyLight sky, int[] floors) {
        if (floors.length != 256) throw new IllegalArgumentException("Native SKY floor has256 block columns");
        ((Tracked)sky).unbound$externalSkyFloors(floors.clone()); apply(sky);
    }
    public static void clear(ChunkSkyLight sky) { ((Tracked)sky).unbound$externalSkyFloors(null); }
    public static void replace(Chunk chunk, int[] floors) {
        clear(chunk.getChunkSkyLight()); chunk.refreshSurfaceY();
        // ChunkSkyLight packs offsets in ceilLog2(height+2) bits. The legacy4064 chart
        // has fewer than33 spare entries, so a virtual excluded floor must fit that
        // actual native representation. This checked local bound never changes its owner.
        int capacity = net.minecraft.util.math.MathHelper.smallestEncompassingPowerOfTwo(Math.addExact(chunk.getHeight(), 2));
        int maximum = Math.addExact(chunk.getBottomY(), capacity - 2);
        int[] checked = floors.clone();
        for (int cell = 0; cell < checked.length; cell++) checked[cell] = Math.min(checked[cell], maximum);
        install(chunk.getChunkSkyLight(), checked);
    }
    public static void apply(ChunkSkyLight sky) {
        int[] floors = ((Tracked)sky).unbound$externalSkyFloors();
        if (floors == null) return;
        for (int cell = 0; cell < 256; cell++) if (floors[cell] > sky.get(cell & 15, cell >> 4)) sky.set(cell, floors[cell]);
    }
    public static boolean excludes(ChunkSkyLight sky, int x, int y, int z) {
        int[] floors = ((Tracked)sky).unbound$externalSkyFloors();
        return floors != null && floors[x + z * 16] > (long)y + 1;
    }
}
