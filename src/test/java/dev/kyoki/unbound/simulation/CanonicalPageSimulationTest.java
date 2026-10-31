package dev.kyoki.unbound.simulation;

import static org.junit.jupiter.api.Assertions.*;

import dev.kyoki.unbound.pager.mc.CanonicalTickMetadata;
import java.util.Map;
import java.util.Optional;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtList;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.tick.ChunkTickScheduler;
import net.minecraft.world.tick.OrderedTick;
import net.minecraft.world.tick.Tick;
import net.minecraft.world.tick.TickPriority;
import org.junit.jupiter.api.Test;

class CanonicalPageSimulationTest {
    @Test void mixedSectionClocksNeverGiveFreshSectionsTheirNeighboursAge() {
        var merged = clock(900, 30);
        CanonicalPageSimulation.prepare(merged, Map.of(-3, clock(100, 3), 7, clock(700, 0), 8, new NbtCompound()), false);
        assertFalse(merged.contains(SimulationCatchUp.TIME_TAG));
        assertFalse(merged.contains(SimulationCatchUp.SPEED_TAG));
        assertEquals(clock(100, 3), CanonicalPageSimulation.sectionMetadata(merged, -3));
        assertEquals(clock(700, 0), CanonicalPageSimulation.sectionMetadata(merged, 7));
        assertEquals(new NbtCompound(), CanonicalPageSimulation.sectionMetadata(merged, 8));
        assertEquals(new NbtCompound(), CanonicalPageSimulation.sectionMetadata(merged, 9));
        var pages = merged.getList(CanonicalPageSimulation.PAGES_TAG, 10);
        assertEquals(2, pages.size());
        assertEquals(-3, pages.getCompound(0).getInt("section"));
        assertEquals(7, pages.getCompound(1).getInt("section"));
    }

    @Test void legacyClockFallbackStopsAsSoonAsPageMetadataExists() {
        var root = clock(123, 4);
        assertEquals(clock(123, 4), CanonicalPageSimulation.sectionMetadata(root, -48));
        root.put(CanonicalPageSimulation.PAGES_TAG, new NbtList());
        assertEquals(new NbtCompound(), CanonicalPageSimulation.sectionMetadata(root, -48));
        CanonicalPageSimulation.prepare(root, Map.of(2, clock(123, -1)), false);
        assertEquals(clock(123, 0), CanonicalPageSimulation.sectionMetadata(root, 2));
    }

    @Test void ordinaryAssemblyPreservesBothAssignedAndPendingQueueMetadata() {
        var root = queues();
        var original = root.copy();
        CanonicalPageSimulation.prepare(root, Map.of(), false);
        assertEquals(original.get("block_ticks"), root.get("block_ticks"));
        assertEquals(original.get("fluid_ticks"), root.get("fluid_ticks"));
    }

    @Test void d24NormalizesOnlyUnactivatedCallbacksBeforeRealNativeActivation() {
        var root = queues();
        for (String key : new String[]{"block_ticks", "fluid_ticks"}) {
            var list = root.getList(key, 10);
            var assigned = list.getCompound(0).copy();
            CanonicalPageSimulation.prepare(root, Map.of(), true);
            assertEquals(assigned, list.getCompound(0), "assigned deadline, order and native delay remain exact");
            assertEquals(-1, list.getCompound(1).getLong(CanonicalTickMetadata.PENDING));
            assertEquals(-2, list.getCompound(2).getLong(CanonicalTickMetadata.PENDING));
            var restored = ChunkTickScheduler.create(list, Optional::of, new ChunkPos(0, 0));
            restored.disable(5000);
            assertEquals(new OrderedTick<>("test:assigned", new BlockPos(3, -240, 4), 1000, TickPriority.NORMAL, 37), restored.pollNextTick());
            assertEquals(new OrderedTick<>("test:pending", new BlockPos(3, 272, 4), 5012, TickPriority.NORMAL, -2), restored.pollNextTick());
            assertEquals(new OrderedTick<>("test:pending", new BlockPos(3, 288, 4), 5020, TickPriority.NORMAL, -1), restored.pollNextTick());
            assertNull(restored.pollNextTick());
        }
    }

    @Test void freshCallbacksCannotCollideWithRetainedNegativeNativeOrder() {
        var root = queues();
        var entries = root.getList("block_ticks", 10);
        var assigned = entries.getCompound(0);
        assigned.putLong(CanonicalTickMetadata.DEADLINE, 5012);
        assigned.putLong(CanonicalTickMetadata.ORDER, -1);
        var unchanged = assigned.copy();
        CanonicalPageSimulation.prepare(root, Map.of(), true);
        assertEquals(unchanged, assigned);
        assertEquals(-3, entries.getCompound(2).getLong(CanonicalTickMetadata.PENDING));
        assertEquals(-2, entries.getCompound(1).getLong(CanonicalTickMetadata.PENDING));
        var restored = ChunkTickScheduler.create(entries, Optional::of, new ChunkPos(0, 0));
        restored.disable(5000);
        var fresh = restored.pollNextTick();
        var retained = restored.pollNextTick();
        assertEquals(new OrderedTick<>("test:pending", new BlockPos(3, 272, 4), 5012, TickPriority.NORMAL, -3), fresh);
        assertEquals(new OrderedTick<>("test:assigned", new BlockPos(3, -240, 4), 5012, TickPriority.NORMAL, -1), retained);
        assertTrue(OrderedTick.TRIGGER_TICK_COMPARATOR.compare(fresh, retained) < 0);
    }

    @Test void exhaustedNativeOrderSpaceFailsInsteadOfWrapping() {
        var root = queues();
        var assigned = root.getList("block_ticks", 10).getCompound(0);
        assigned.putLong(CanonicalTickMetadata.ORDER, Long.MIN_VALUE);
        var unchanged = assigned.copy();
        assertThrows(ArithmeticException.class, () -> CanonicalPageSimulation.prepare(root, Map.of(), true));
        assertEquals(unchanged, assigned);
    }

    private static NbtCompound queues() {
        var root = new NbtCompound();
        for (String key : new String[]{"block_ticks", "fluid_ticks"}) {
            var list = new NbtList();
            var assigned = new Tick<>("test:assigned", new BlockPos(3, -240, 4), -900, TickPriority.NORMAL).toNbt(value -> value);
            assigned.putLong(CanonicalTickMetadata.DEADLINE, 1000);
            assigned.putLong(CanonicalTickMetadata.ORDER, 37);
            list.add(assigned);
            var later = new Tick<>("test:pending", new BlockPos(3, 288, 4), 20, TickPriority.NORMAL).toNbt(value -> value);
            later.putLong(CanonicalTickMetadata.PENDING, -2); list.add(later);
            var earlier = new Tick<>("test:pending", new BlockPos(3, 272, 4), 12, TickPriority.NORMAL).toNbt(value -> value);
            earlier.putLong(CanonicalTickMetadata.PENDING, -1); list.add(earlier);
            root.put(key, list);
        }
        return root;
    }

    private static NbtCompound clock(long time, int speed) {
        var metadata = new NbtCompound();
        metadata.putLong(SimulationCatchUp.TIME_TAG, time);
        metadata.putInt(SimulationCatchUp.SPEED_TAG, speed);
        return metadata;
    }
}
