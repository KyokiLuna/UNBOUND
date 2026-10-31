package dev.kyoki.unbound.pager.mc;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.Optional;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.tick.ChunkTickScheduler;
import net.minecraft.world.tick.OrderedTick;
import net.minecraft.world.tick.Tick;
import net.minecraft.world.tick.TickPriority;
import org.junit.jupiter.api.Test;

class CanonicalTickMetadataTest {
    @Test void resavingBeforeNativeActivationRetainsAssignedDeadlinesAndOrder() {
        String type = "test:block";
        var source = new ChunkTickScheduler<String>();
        var expected = new OrderedTick<>(type, new BlockPos(3, 272, 4), 1000, TickPriority.HIGH, -17);
        source.scheduleTick(expected);
        var firstSave = source.toNbt(700, value -> value);
        CanonicalTickMetadata.annotate(source, firstSave, value -> value);
        var loaded = ChunkTickScheduler.create(firstSave, Optional::of, new ChunkPos(0, 0));
        assertTrue(loaded.getQueueAsStream().findAny().isEmpty(), "FULL need not have activated its scheduler");

        var secondSave = loaded.toNbt(2000, value -> value);
        CanonicalTickMetadata.annotate(loaded, secondSave, value -> value);
        assertEquals(1000, secondSave.getCompound(0).getLong(CanonicalTickMetadata.DEADLINE));
        assertEquals(-17, secondSave.getCompound(0).getLong(CanonicalTickMetadata.ORDER));
        assertFalse(secondSave.getCompound(0).contains(CanonicalTickMetadata.PENDING));
        var reloaded = ChunkTickScheduler.create(secondSave, Optional::of, new ChunkPos(0, 0));
        reloaded.disable(5000);
        assertEquals(expected, reloaded.pollNextTick());
        assertNull(reloaded.pollNextTick());
    }

    @Test void resavingBeforeNativeActivationRetainsPendingOrderAcrossReorderedPages() {
        String type = "test:fluid";
        var first = new Tick<>(type, new BlockPos(3, -240, 4), 12, TickPriority.NORMAL);
        var second = new Tick<>(type, new BlockPos(3, 272, 4), 12, TickPriority.NORMAL);
        var source = new ChunkTickScheduler<>(List.of(first, second));
        var entries = source.toNbt(700, value -> value);
        CanonicalTickMetadata.annotate(source, entries, value -> value);
        var reverse = new NbtList(); reverse.add(entries.get(1)); reverse.add(entries.get(0));
        var loaded = ChunkTickScheduler.create(reverse, Optional::of, new ChunkPos(0, 0));
        var resaved = loaded.toNbt(2000, value -> value);
        CanonicalTickMetadata.annotate(loaded, resaved, value -> value);
        var reloaded = ChunkTickScheduler.create(resaved, Optional::of, new ChunkPos(0, 0));
        reloaded.disable(5000);
        assertEquals(first.createOrderedTick(5000, -2), reloaded.pollNextTick());
        assertEquals(second.createOrderedTick(5000, -1), reloaded.pollNextTick());
        assertNull(reloaded.pollNextTick());
    }

    @Test void nativeActivationRetainsAbsoluteDeadlinesAndTieOrderAcrossPageSaveEpochs() {
        String type = "test:block";
        var lower = new ChunkTickScheduler<String>();
        var upper = new ChunkTickScheduler<String>();
        var first = new OrderedTick<>(type, new BlockPos(3, -240, 4), 1000, TickPriority.NORMAL, 3);
        var second = new OrderedTick<>(type, new BlockPos(3, 272, 4), 1000, TickPriority.NORMAL, 9);
        lower.scheduleTick(first); upper.scheduleTick(second);
        var a = lower.toNbt(700, value -> value);
        var b = upper.toNbt(900, value -> value);
        CanonicalTickMetadata.annotate(lower, a, value -> value);
        CanonicalTickMetadata.annotate(upper, b, value -> value);
        // Assembly order and native activation time may both differ from the original save.
        var combined = new NbtList(); combined.addAll(b); combined.addAll(a);
        var restored = ChunkTickScheduler.create(combined, Optional::of, new ChunkPos(0, 0));
        restored.disable(5000);
        assertEquals(first, restored.pollNextTick());
        assertEquals(second, restored.pollNextTick());
        assertNull(restored.pollNextTick());
        assertFalse(restored.isQueued(first.pos(), type));
    }

    @Test void unassignedTicksRetainRelativeDelaysAndNativePendingOrder() {
        String type = "test:fluid";
        var first = new Tick<>(type, new BlockPos(3, -240, 4), 12, TickPriority.NORMAL);
        var second = new Tick<>(type, new BlockPos(3, 272, 4), 12, TickPriority.NORMAL);
        var source = new ChunkTickScheduler<>(List.of(first, second));
        var entries = source.toNbt(700, value -> value);
        CanonicalTickMetadata.annotate(source, entries, value -> value);
        assertEquals(-2, entries.getCompound(0).getLong(CanonicalTickMetadata.PENDING));
        assertFalse(entries.getCompound(0).contains(CanonicalTickMetadata.DEADLINE));
        var reverse = new NbtList(); reverse.add(entries.get(1)); reverse.add(entries.get(0));
        var restored = ChunkTickScheduler.create(reverse, Optional::of, new ChunkPos(0, 0));
        restored.disable(5000);
        assertEquals(first.createOrderedTick(5000, -2), restored.pollNextTick());
        assertEquals(second.createOrderedTick(5000, -1), restored.pollNextTick());
    }

    @Test void ordinaryUnstampedNativeFilesKeepTheirActivationSemantics() {
        String type = "test:legacy";
        var tick = new Tick<>(type, new BlockPos(3, 16, 4), 12, TickPriority.HIGH);
        var entries = new NbtList(); entries.add(tick.toNbt(value -> value));
        var restored = ChunkTickScheduler.create(entries, Optional::of, new ChunkPos(0, 0));
        restored.disable(5000);
        assertEquals(tick.createOrderedTick(5000, -1), restored.pollNextTick());
    }
}
