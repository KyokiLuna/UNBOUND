package dev.kyoki.unbound.worldgen;

import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.SkyIslands;
import dev.kyoki.unbound.spatial.SpaceId;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class IslandColumnCacheTest {
    @Test void allGroupsMatchTheSamplerAcrossClippedEndsAndOreHalos() {
        var space = new SpaceId("unbound:overworld");
        var huge = ExactInteger.ONE.shiftLeft(10000);
        int occupied = 0;
        for (var origin : new ExactInteger[]{ExactInteger.ZERO, huge, huge.negate()}) {
            for (int offset : new int[]{0, 1, 16, 255}) {
                int height = offset == 16 ? 432 : 4064;
                var y = origin.add(ExactInteger.of(SkyIslands.BASE_Y + offset));
                var sampler = SkyIslands.at(81, space, huge, y, ExactInteger.ZERO);
                var direct = SkyIslands.at(81, space, huge, y, ExactInteger.ZERO);
                var cache = new VerticalTerrainGeneration.UpperColumns(sampler, height);
                int first = direct.groupBottom(0);
                // Ore scans can visit the start of the first group below the clipped window.
                for (int start = direct.groupBottom(height - 1); start >= first; start -= SkyIslands.CELL_BLOCKS) {
                    int last = Math.min(height, start + SkyIslands.CELL_BLOCKS) - 1;
                    for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                        var expected = direct.column(x, start, z);
                        var actual = cache.column(x, last, z);
                        assertEquals(expected, actual);
                        assertSame(actual, cache.column(x, start, z));
                        if (actual.bottom() <= actual.surface()) occupied++;
                    }
                }
                // Revisit after more than sixteen groups to catch slot aliasing.
                assertEquals(direct.column(10, height - 1, 7), cache.column(10, height - 1, 7));
            }
        }
        assertTrue(occupied > 0);
    }
}
