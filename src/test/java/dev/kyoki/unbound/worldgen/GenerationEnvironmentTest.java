package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigInteger;
import java.time.LocalDate;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.world.Difficulty;
import net.minecraft.world.LocalDifficulty;
import org.junit.jupiter.api.Test;

class GenerationEnvironmentTest {
    @org.junit.jupiter.api.BeforeAll static void bootstrapVanilla() { WorldgenSampling.registries(); }
    @Test void generatedDrownedDifficultyIsIndependentOfElapsedWorldTimeAndMoon() {
        // OceanRuinGenerator:195 -> DrownedEntity:97 -> ZombieEntity:441 persists difficulty-dependent gear/attributes.
        var young = new LocalDifficulty(Difficulty.HARD, 0, 0, 0);
        var aged = new LocalDifficulty(Difficulty.HARD, 2_000_000, 0, 1);
        assertNotEquals(young.getClampedLocalDifficulty(), aged.getClampedLocalDifficulty());
        var generated = GenerationEnvironment.difficulty(Difficulty.HARD);
        assertEquals(young.getLocalDifficulty(), generated.getLocalDifficulty());
        assertEquals(young.getClampedLocalDifficulty(), generated.getClampedLocalDifficulty());
        assertEquals(0, GenerationEnvironment.moonSize(), "CatEntity.initialize uses the moon directly as well");
        for (Difficulty difficulty : Difficulty.values())
            assertEquals(difficulty, GenerationEnvironment.difficulty(difficulty).getGlobalDifficulty());
    }

    @Test void halloweenClockIsReadOnlyOutsideTheExplicitGenerationScopeAndRestoresAfterFailure() {
        var context = new WorldgenSampling(41).logical.context(WorldgenSampling.tileFrame(BigInteger.ZERO, BigInteger.ZERO));
        var clockReads = new AtomicInteger();
        java.util.function.Supplier<LocalDate> halloween = () -> { clockReads.incrementAndGet(); return LocalDate.of(2026, 10, 31); };
        assertEquals(LocalDate.of(2026, 10, 31), GenerationEnvironment.date(halloween));
        var first = EntityGeneration.call(context, EntityGeneration.Stage.FEATURES, 1, 2, () -> GenerationEnvironment.date(halloween));
        var second = EntityGeneration.call(context, EntityGeneration.Stage.POPULATION, 1, 2, () -> GenerationEnvironment.date(halloween));
        assertEquals(first, second);
        assertFalse(first.getMonthValue() == 10 && first.getDayOfMonth() == 31);
        assertEquals(1, clockReads.get(), "Generation must not consume the wall clock at all");
        assertThrows(IllegalStateException.class, () -> EntityGeneration.run(context, EntityGeneration.Stage.FEATURES, 1, 2, () -> {
            GenerationEnvironment.date(halloween); throw new IllegalStateException("fixture");
        }));
        assertEquals(LocalDate.of(2026, 10, 31), GenerationEnvironment.date(halloween));
        assertEquals(2, clockReads.get());
    }

    @Test void bothNativeHalloweenConsumersLoadWithTheRequiredMixinTargets() throws ClassNotFoundException {
        Class.forName("net.minecraft.entity.mob.ZombieEntity");
        Class.forName("net.minecraft.entity.mob.AbstractSkeletonEntity");
    }
}
