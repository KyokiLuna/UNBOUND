package dev.kyoki.unbound.pager.mc;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Arrays;
import java.util.Random;
import org.junit.jupiter.api.Test;

class IslandLightGridTest {
    @Test void sealedAndDaylitGroupsSkipScratchButKeepTheLastOpening() {
        for (int base : new int[]{-1984, -192, 64, 320, 1856}) {
            int[] row = new int[256];
            Arrays.fill(row, base + 256);
            assertTrue(IslandLightGrid.lowest(row, base) > base + 255);
            row[255]--;
            assertEquals(base + 255, IslandLightGrid.lowest(row, base));
            assertEquals(base, IslandLightGrid.lowest(null, base));
            Arrays.fill(row, base);
            int high = IslandLightGrid.highest(base, row, null, null, null, null);
            assertEquals(base, high);
            assertNull(IslandLightGrid.stage(null, base, high, row, null, null, null, null));
            int[] rim = row.clone();
            rim[239] = Integer.MAX_VALUE; // Not on the north neighbor's south face.
            assertEquals(base, IslandLightGrid.highest(base, row, rim, null, null, null));
            rim[255] = base + 2000; // An excluded roof can exceed this physical group.
            high = IslandLightGrid.highest(base, row, rim, null, null, null);
            assertEquals(base + 2000, high);
            int[] scratch = IslandLightGrid.stage(null, base, high, row, rim, null, null, null);
            assertEquals(base + 2000, scratch[16]);
            assertSame(scratch, IslandLightGrid.stage(scratch, base, base, row, null, null, null, null));
            rim[255] = base;
            assertEquals(base + 2000, scratch[16], "sweep must not alias later edits");
            assertEquals(base, IslandLightGrid.highest(base, row, rim, null, null, null));
        }
    }

    @Test void signedRowsMissingNeighborsAndReusedMasksMatchIndependentGrid() {
        var random = new Random(156);
        int[] scratch = null;
        for (int n = 0; n < 512; n++) {
            int base = (n % 16 - 8) * 256 + 64;
            int[][] rows = new int[5][];
            for (int i = 0; i < 5; i++) {
                if ((n & (1 << i)) == 0) continue;
                rows[i] = new int[256];
                for (int k = 0; k < 256; k++) rows[i][k] = base + random.nextInt(257);
            }
            int[] expected = new int[340];
            int min = Integer.MAX_VALUE, max = base;
            for (int z = -1; z <= 16; z++) for (int x = -1; x <= 16; x++) {
                if ((x == -1 || x == 16) && (z == -1 || z == 16)) continue;
                int owner = z < 0 ? 1 : z == 16 ? 2 : x < 0 ? 3 : x == 16 ? 4 : 0;
                int value = rows[owner] == null ? base : rows[owner][(z & 15) * 16 + (x & 15)];
                expected[(z + 1) * 18 + x + 1] = value;
                if (owner == 0) min = Math.min(min, value);
                max = Math.max(max, value);
            }
            Arrays.fill(expected, 324, 340, 65535);
            assertEquals(min, IslandLightGrid.lowest(rows[0], base));
            int high = IslandLightGrid.highest(base, rows[0], rows[1], rows[2], rows[3], rows[4]);
            assertEquals(max, high);
            int[] next = IslandLightGrid.stage(scratch, base, high, rows[0], rows[1], rows[2], rows[3], rows[4]);
            if (scratch != null) assertSame(scratch, next);
            if (high > base) {
                assertArrayEquals(expected, next);
                Arrays.fill(next, 324, 340, 0);
            }
            scratch = next;
        }
    }
}
