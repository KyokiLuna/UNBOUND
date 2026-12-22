package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.management.ManagementFactory;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.world.chunk.PalettedContainer;
import net.minecraft.util.crash.CrashException;
import net.minecraft.util.thread.LockHelper;
import org.junit.jupiter.api.Test;

class PaletteGuardTest {
    @Test void idleAndUncontendedPalettesStayCompact() {
        if (!(ManagementFactory.getThreadMXBean() instanceof com.sun.management.ThreadMXBean bean)
                || !bean.isThreadAllocatedMemoryEnabled()) return;
        var guards = new PaletteGuard[32768];
        long thread = Thread.currentThread().getId();
        for (int round = 0; round < 2; round++) {
            long start = bean.getThreadAllocatedBytes(thread);
            for (int i = 0; i < guards.length; i++) guards[i] = new PaletteGuard();
            for (var guard : guards) guard.lock();
            for (var guard : guards) guard.unlock();
            long bytes = bean.getThreadAllocatedBytes(thread) - start;
            System.out.println("Palette guard allocation " + bytes);
            if (round > 0) assertTrue(bytes <= guards.length * 32L, "allocated " + bytes);
        }
    }

    @Test void contendedOwnerAndWaiterSeeOneNativeCrash() throws Exception {
        var nativeGuard = new LockHelper("PalettedContainer");
        var guard = new PaletteGuard();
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
