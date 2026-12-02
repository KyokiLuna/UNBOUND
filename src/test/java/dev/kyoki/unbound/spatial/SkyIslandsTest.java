package dev.kyoki.unbound.spatial;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayDeque;
import java.util.EnumSet;
import org.junit.jupiter.api.Test;

class SkyIslandsTest {
    private static final SpaceId OVERWORLD = new SpaceId("unbound:overworld");
    private static final long SEED = 0x554e424f554e44L;

    @Test void terrainHasExplorableLandAndOpenRoutesWithSeparatedAltitudes() {
        int side = 160, step = 32;
        int largest = 0, small = 0, medium = 0, land = 0, total = 0;
        var biomes = EnumSet.noneOf(SkyIslands.Biome.class);
        var sample = SkyIslands.at(SEED, OVERWORLD, ExactInteger.ZERO, ExactInteger.ZERO, ExactInteger.ZERO);
        for (int group = 576; group < 2880; group += SkyIslands.CELL_BLOCKS) {
            var occupied = new boolean[side][side];
            for (int z = 0; z < side; z++) for (int x = 0; x < side; x++) {
                int px = (x - side / 2) * step, pz = (z - side / 2) * step;
                var column = sample.column(px, group, pz);
                if (group == 576) {
                    var gap = sample.column(px, 400, pz);
                    assertTrue(gap.bottom() > gap.surface());
                }
                total++;
                if (column.bottom() > column.surface()) continue;
                occupied[z][x] = true;
                land++;
                biomes.add(column.biome());
                assertTrue(column.bottom() >= group + 32);
                assertTrue(column.surface() + 12 <= group + 224);
                var next = sample.column(px, group + SkyIslands.CELL_BLOCKS, pz);
                if (next.bottom() <= next.surface()) assertTrue(next.bottom() - column.surface() >= 64);
            }
            for (int z = 0; z < side; z++) for (int x = 0; x < side; x++) {
                if (!occupied[z][x]) continue;
                int area = measure(occupied, x, z);
                largest = Math.max(largest, area);
                if (area >= 4 && area < 25) small++;
                if (area >= 40 && area <= 240) medium++;
            }
        }
        double coverage = (double)land / total;
        assertTrue(coverage > 0.07 && coverage < 0.30, "sampled horizontal coverage: " + coverage);
        assertTrue(largest > 120 && small > 10 && medium > 10,
                "connected areas at 32-block spacing: largest=" + largest + ", small=" + small + ", medium=" + medium);
        assertTrue(biomes.containsAll(EnumSet.of(SkyIslands.Biome.TAIGA, SkyIslands.Biome.MUSHROOM_FIELDS,
                SkyIslands.Biome.FOREST, SkyIslands.Biome.PLAINS)));
    }

    @Test void independentChartsAgreeAcrossTileBoundariesAtSymbolicMagnitudes() {
        var huge = ExactInteger.parse("2^(10^100)");
        var a = SkyIslands.at(SEED, OVERWORLD, huge, huge, huge.negate());
        var b = SkyIslands.at(SEED, OVERWORLD, huge.add(ExactInteger.of(1024)),
                huge.subtract(ExactInteger.of(256)), huge.negate().subtract(ExactInteger.of(1024)));
        int land = 0;
        for (int y = -768; y <= 768; y += 256) for (int z = -1200; z <= 1200; z += 73) for (int x = -1200; x <= 1200; x += 89) {
            var left = a.column(x, y, z);
            var right = b.column(x - 1024, y + 256, z + 1024);
            assertEquals(left.biome(), right.biome());
            assertEquals(left.podzol(), right.podzol());
            if (left.bottom() <= left.surface()) {
                assertEquals(left.bottom() + 256, right.bottom());
                assertEquals(left.surface() + 256, right.surface());
                land++;
            } else assertTrue(right.bottom() > right.surface());
        }
        assertTrue(land > 100);
    }

    private static int measure(boolean[][] occupied, int x, int z) {
        int side = occupied.length, area = 0;
        var work = new ArrayDeque<Integer>();
        enqueue(occupied, work, x, z);
        while (!work.isEmpty()) {
            int pos = work.removeFirst();
            int px = pos % side, pz = pos / side;
            area++;
            enqueue(occupied, work, px - 1, pz);
            enqueue(occupied, work, px + 1, pz);
            enqueue(occupied, work, px, pz - 1);
            enqueue(occupied, work, px, pz + 1);
        }
        return area;
    }

    private static void enqueue(boolean[][] occupied, ArrayDeque<Integer> work, int x, int z) {
        if (x < 0 || z < 0 || x >= occupied.length || z >= occupied.length || !occupied[z][x]) return;
        occupied[z][x] = false;
        work.addLast(z * occupied.length + x);
    }
}
