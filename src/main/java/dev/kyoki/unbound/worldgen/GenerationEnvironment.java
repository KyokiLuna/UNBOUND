package dev.kyoki.unbound.worldgen;

import java.time.LocalDate;
import java.util.function.Supplier;
import net.minecraft.world.Difficulty;
import net.minecraft.world.LocalDifficulty;
import net.minecraft.world.World;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;

/** A stable generation environment; private fresh-world regions never inherit live elapsed time or moon state. */
public final class GenerationEnvironment {
    private static final LocalDate GENERATION_DATE = LocalDate.of(2000, 1, 1);
    private GenerationEnvironment() { }

    /**
     * ChunkRegion.java:353-357 otherwise uses live time/moon. OceanRuinGenerator:195 passes it to
     * DrownedEntity:97 -> ZombieEntity:441-481, which persists difficulty-dependent equipment and attributes.
     */
    public static LocalDifficulty difficulty(Difficulty global) { return new LocalDifficulty(global, 0, 0, 0); }

    /** CatEntity.java:366 chooses a persisted variant directly from the moon, independently of LocalDifficulty. */
    public static float moonSize() { return 0; }

    /** PiglinBruteBrain:60-62 stores the owning world's key in its generated HOME memory. */
    public static RegistryKey<World> dimension(World world, RegistryKey<World> physical) {
        GenerationContext context = GenerationContext.current();
        return EntityGeneration.active() && context != null && context.generator().owns(world)
                ? RegistryKey.of(RegistryKeys.WORLD, context.generator().logicalDimension()) : physical;
    }

    /** ZombieEntity:473 and AbstractSkeletonEntity:157 consult the wall clock for persisted Halloween equipment. */
    public static LocalDate date() { return date(LocalDate::now); }

    static LocalDate date(Supplier<LocalDate> today) { return EntityGeneration.active() ? GENERATION_DATE : today.get(); }
}
