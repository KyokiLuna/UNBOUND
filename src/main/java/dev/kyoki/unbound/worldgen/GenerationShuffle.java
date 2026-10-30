package dev.kyoki.unbound.worldgen;

import java.util.Collections;
import java.util.List;
import net.minecraft.util.math.random.Random;

/** Use the captured generation stream at source-reviewed native shuffles that otherwise use global randomness. */
public final class GenerationShuffle {
    private GenerationShuffle() { }

    public static <T> void shuffle(List<T> positions, Random random) {
        if (GenerationContext.current() == null) {
            Collections.shuffle(positions);
            return;
        }
        // The same Fisher–Yates draw order as vanilla Util.shuffle(ObjectArrayList, Random):980-985.
        for (int remaining = positions.size(); remaining > 1; remaining--)
            Collections.swap(positions, remaining - 1, random.nextInt(remaining));
    }
}
