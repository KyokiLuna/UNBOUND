package dev.kyoki.unbound.pager.mc;

import java.util.Arrays;

/** Physical SKY cutoffs for one island atmosphere. Missing rows start at the group floor. */
final class IslandLightGrid {
    static final int STRIDE = 18;
    static final int ACTIVE_ROWS = STRIDE * STRIDE;

    private IslandLightGrid() {}

    static int lowest(int[] center, int base) {
        if (center == null) return base;
        if (center[0] == base) return base;
        int a = Integer.MAX_VALUE, b = a, c = a, d = a;
        for (int i = 0; i < 256; i += 4) {
            a = Math.min(a, center[i]);
            b = Math.min(b, center[i + 1]);
            c = Math.min(c, center[i + 2]);
            d = Math.min(d, center[i + 3]);
        }
        return Math.min(Math.min(a, b), Math.min(c, d));
    }

    static int highest(int base, int[] center, int[] north, int[] south, int[] west, int[] east) {
        int a = base, b = base, c = base, d = base;
        if (center != null) for (int i = 0; i < 256; i += 4) {
            a = Math.max(a, center[i]);
            b = Math.max(b, center[i + 1]);
            c = Math.max(c, center[i + 2]);
            d = Math.max(d, center[i + 3]);
        }
        for (int i = 0; i < 16; i++) {
            if (north != null) a = Math.max(a, north[240 + i]);
            if (south != null) b = Math.max(b, south[i]);
            if (west != null) c = Math.max(c, west[16 * i + 15]);
            if (east != null) d = Math.max(d, east[16 * i]);
        }
        return Math.max(Math.max(a, b), Math.max(c, d));
    }

    static int[] stage(int[] grid, int base, int high, int[] center, int[] north, int[] south, int[] west, int[] east) {
        // A fully daylit group can clear each present layer without sampling any mixed cells.
        if (high == base) return grid;
        if (grid == null) grid = new int[ACTIVE_ROWS + 16];
        for (int i = 0; i < 16; i++) {
            int row = (i + 1) * STRIDE;
            if (center == null) Arrays.fill(grid, row + 1, row + 17, base);
            else System.arraycopy(center, 16 * i, grid, row + 1, 16);
            grid[i + 1] = north == null ? base : north[240 + i];
            grid[17 * STRIDE + i + 1] = south == null ? base : south[i];
            grid[row] = west == null ? base : west[16 * i + 15];
            grid[row + 17] = east == null ? base : east[16 * i];
        }
        Arrays.fill(grid, ACTIVE_ROWS, grid.length, 0xffff);
        return grid;
    }
}
