package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.lang.management.ManagementFactory;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.block.BlockState;
import net.minecraft.world.chunk.PalettedContainer;
import net.minecraft.util.crash.CrashException;
import net.minecraft.util.thread.LockHelper;
import org.junit.jupiter.api.Test;

class PaletteGuardTest {
    private static final class Owner {
        @PaletteGuard.Slot private volatile LockHelper state;
        private static final VarHandle SLOT = PaletteGuard.access(MethodHandles.lookup());

        void lock() { PaletteGuard.lock(SLOT, this); }
        void unlock() { PaletteGuard.unlock(SLOT, this); }
    }

    @Test void missingOrAmbiguousSlotCannotShareState() {
        class Ambiguous {
            @PaletteGuard.Slot volatile LockHelper left, right;
            static VarHandle access() { return PaletteGuard.access(MethodHandles.lookup()); }
        }
        assertThrows(IllegalStateException.class, () -> PaletteGuard.access(MethodHandles.lookup()));
        assertThrows(IllegalStateException.class, Ambiguous::access);
        assertThrows(IllegalStateException.class, new Owner()::unlock);
    }

    @Test void noSeparateDetectorPerTransformedPalette() throws Exception {
        WorldgenSampling.registries();
        for (var field : PalettedContainer.class.getDeclaredFields()) {
            assertNotEquals(PaletteGuard.class, field.getType(), field.toString());
        }
        var slot = PaletteGuard.access(MethodHandles.privateLookupIn(PalettedContainer.class, MethodHandles.lookup()));
        var first = new PalettedContainer<>(Block.STATE_IDS, Blocks.AIR.getDefaultState(),
                PalettedContainer.PaletteProvider.BLOCK_STATE);
        var copy = first.copy();
        assertNull(slot.getVolatile(first));
        first.lock();
        try {
            assertSame(PaletteGuard.placeholder(), slot.getVolatile(first));
            assertNull(slot.getVolatile(copy));
        } finally { first.unlock(); }
        assertNull(slot.getVolatile(first));

        var custom = new PalettedContainer<BlockState>(Block.STATE_IDS, Blocks.AIR.getDefaultState(),
                PalettedContainer.PaletteProvider.BLOCK_STATE) {};
        custom.lock();
        try { assertNull(slot.getVolatile(custom)); }
        finally { custom.unlock(); }
        assertEquals(contend(custom::lock, custom::unlock), contend(first::lock, first::unlock));
        assertNull(slot.getVolatile(custom));
        assertNotNull(slot.getVolatile(first));
        assertNotSame(PaletteGuard.placeholder(), slot.getVolatile(first));
        assertNull(slot.getVolatile(copy));
    }

    @Test void idleAndUncontendedPalettesStayCompact() {
        if (!(ManagementFactory.getThreadMXBean() instanceof com.sun.management.ThreadMXBean bean)
                || !bean.isThreadAllocatedMemoryEnabled()) return;
        var guards = new Owner[32768];
        long thread = Thread.currentThread().getId();
        for (int round = 0; round < 2; round++) {
            long start = bean.getThreadAllocatedBytes(thread);
            for (int i = 0; i < guards.length; i++) guards[i] = new Owner();
            for (var guard : guards) guard.lock();
            for (var guard : guards) guard.unlock();
            long bytes = bean.getThreadAllocatedBytes(thread) - start;
            System.out.println("Palette guard allocation " + bytes);
            if (round > 0) assertTrue(bytes <= guards.length * 32L, "allocated " + bytes);
        }
    }

    @Test void contendedOwnerAndWaiterSeeOneNativeCrash() throws Exception {
        WorldgenSampling.registries();
        var nativeGuard = new LockHelper("PalettedContainer");
        var guard = new Owner();
        String control = contend(nativeGuard::lock, nativeGuard::unlock);
        assertEquals(control, contend(guard::lock, guard::unlock));
    }

    @Test void transformedPalettesAndCopiesHaveIndependentDetectors() throws Exception {
        WorldgenSampling.registries();
        var first = new PalettedContainer<>(Block.STATE_IDS, Blocks.AIR.getDefaultState(),
                PalettedContainer.PaletteProvider.BLOCK_STATE);
        var second = first.copy();
        first.lock();
        try {
            second.lock();
            second.unlock();
        } finally { first.unlock(); }
        assertEquals(contend(first::lock, first::unlock), contend(second::lock, second::unlock));
    }

    private static String contend(Runnable acquire, Runnable release) throws Exception {
        var observed = new AtomicReference<Throwable>();
        acquire.run();
        Thread other = new Thread(() -> {
            try { acquire.run(); }
            catch (Throwable failure) { observed.set(failure); }
        }, "second palette writer");
        other.setDaemon(true);
        other.start();
        try {
            long end = System.nanoTime() + 5_000_000_000L;
            while (other.getState() != Thread.State.WAITING && other.isAlive() && System.nanoTime() < end)
                Thread.sleep(1);
            assertEquals(Thread.State.WAITING, other.getState());
            var failure = assertThrows(CrashException.class, release::run);
            other.join(5000);
            assertFalse(other.isAlive());
            assertSame(failure, observed.get());
            assertTrue(failure.getMessage().contains("PalettedContainer"));
            return failure.getMessage();
        } finally {
            if (other.isAlive()) other.interrupt();
        }
    }
}
