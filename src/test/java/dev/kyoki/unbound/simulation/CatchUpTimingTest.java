package dev.kyoki.unbound.simulation;

import static org.junit.jupiter.api.Assertions.*;
import java.util.List;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.tick.Tick;
import net.minecraft.world.tick.TickPriority;
import org.junit.jupiter.api.Test;

class CatchUpTimingTest {
    @Test void nativeRestoreUsesTheSaveEpochAndKeepsAbsoluteQueuesAndOrder() {
        var a = new Tick<>("lamp",new BlockPos(1,2,3),-96,TickPriority.HIGH);
        var b = new Tick<>("water",new BlockPos(2,2,3),100,TickPriority.LOW);
        var scheduler = new net.minecraft.world.tick.ChunkTickScheduler<String>(List.of(a,b));
        var pending = (SimulationCatchUp.PendingScheduler)(Object)scheduler;
        // Saved at200, last actual simulation was100. Lamp was originally due104, not4.
        pending.unbound$restoreSavedEpoch(200);
        assertEquals(104,scheduler.peekNextTick().triggerTick());
        assertEquals(TickPriority.HIGH,scheduler.peekNextTick().priority());
        scheduler.scheduleTick(new net.minecraft.world.tick.OrderedTick<>("ordinary",new BlockPos(3,2,3),450,TickPriority.NORMAL,0));
        pending.unbound$restoreSavedEpoch(1000); // Native disable is idempotent once pending ticks are unpacked.
        assertEquals(104,scheduler.pollNextTick().triggerTick());
        assertEquals(300,scheduler.pollNextTick().triggerTick());
        assertEquals(450,scheduler.pollNextTick().triggerTick());
        assertNull(scheduler.pollNextTick());
    }
    @Test void elapsedNeverWrapsOrCreatesTimeOnAResetClock() {
        assertEquals(0,CatchUpTiming.elapsed(100,90));
        assertEquals(25,CatchUpTiming.elapsed(100,125));
        assertEquals(Long.MAX_VALUE,CatchUpTiming.trials(Long.MAX_VALUE,4096));
        assertEquals(0,CatchUpTiming.trials(100,0));
    }
    @Test void sparseSelectionsHaveTheVanillaMeanAndVariance() {
        Random random = Random.create(0x51ca7cL);
        int runs=20000, selected=0;
        double squares=0;
        for(int i=0;i<runs;i++) {
            long remaining=4096;
            int count=0;
            while(remaining>0) {
                long skip=CatchUpTiming.failuresBeforeHit(random,1.0/4096.0);
                if(skip>=remaining)break;
                remaining-=skip+1;
                count++;
            }
            selected+=count; squares+=(double)count*count;
        }
        double mean=(double)selected/runs;
        double variance=squares/runs-mean*mean;
        assertEquals(1,mean,0.04);
        assertEquals(1.0-1.0/4096,variance,0.08);
    }
}
