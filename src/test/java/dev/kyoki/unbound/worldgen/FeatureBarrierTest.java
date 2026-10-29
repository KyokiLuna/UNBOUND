package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import java.util.HashSet;
import java.util.Set;
import net.minecraft.server.world.ChunkLevels;
import net.minecraft.world.chunk.ChunkStatus;
import org.junit.jupiter.api.Test;

class FeatureBarrierTest {
    @Test void onlyInitializeLightGetsTheAdditionalOwnerPrerequisite() {
        new WorldgenSampling(31);
        for (ChunkStatus target : ChunkStatus.createOrderedList())
            assertEquals(target == ChunkStatus.INITIALIZE_LIGHT, FeatureBarrier.intercept(target));
        assertEquals(34, ChunkLevels.getLevelFromStatus(ChunkStatus.FEATURES), "the barrier acquires real native FEATURES-level tickets");
    }

    @Test void additionalOwnerDependenciesAreAcyclicUnderTheActualVanillaStatusTable() {
        new WorldgenSampling(31);
        visit(ChunkStatus.FULL, new HashSet<>(), new HashSet<>());
        for (int distance = 0; distance <= ChunkStatus.FEATURES.getTaskMargin(); distance++)
            assertTrue(nativeRequired(ChunkStatus.FEATURES, distance).getIndex() < ChunkStatus.FEATURES.getIndex());
    }

    @Test void nativeRecursionGuardRestoresAfterExceptionsAndNestedCalls() {
        new WorldgenSampling(31);
        assertTrue(FeatureBarrier.intercept(ChunkStatus.INITIALIZE_LIGHT));
        assertThrows(IllegalArgumentException.class, () -> FeatureBarrier.nativeTask(() -> {
            assertFalse(FeatureBarrier.intercept(ChunkStatus.INITIALIZE_LIGHT));
            FeatureBarrier.nativeTask(() -> { assertFalse(FeatureBarrier.intercept(ChunkStatus.INITIALIZE_LIGHT)); return null; });
            assertFalse(FeatureBarrier.intercept(ChunkStatus.INITIALIZE_LIGHT));
            throw new IllegalArgumentException("test restoration");
        }));
        assertTrue(FeatureBarrier.intercept(ChunkStatus.INITIALIZE_LIGHT));
    }

    private static void visit(ChunkStatus target, Set<ChunkStatus> active, Set<ChunkStatus> seen) {
        if (target == ChunkStatus.EMPTY || seen.contains(target)) return;
        assertTrue(active.add(target), "cycle at " + target);
        if (target == ChunkStatus.INITIALIZE_LIGHT) visit(ChunkStatus.FEATURES, active, seen);
        for (int distance = 0; distance <= target.getTaskMargin(); distance++) {
            ChunkStatus required = nativeRequired(target, distance);
            assertTrue(required.getIndex() < target.getIndex(), "dependency must precede " + target);
            visit(required, active, seen);
        }
        active.remove(target); seen.add(target);
    }

    private static ChunkStatus nativeRequired(ChunkStatus target, int distance) {
        return distance == 0 ? target.getPrevious()
                : ChunkStatus.byDistanceFromFull(ChunkStatus.getDistanceFromFull(target) + distance);
    }
}
