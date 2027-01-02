package dev.kyoki.unbound.worldgen;

import java.util.ArrayList;
import net.minecraft.world.gen.feature.OreFeature;
import org.spongepowered.asm.mixin.transformer.meta.MixinMerged;

/** Only replace native operations when the loaded feature has our known mixin handlers.
 * An inner wrapper or redirect would otherwise lose its callback on a cache hit. */
public final class OreFeatureHooks {
    private OreFeatureHooks() {}

    private static final boolean CAN_REPLACE = inspect();

    public static boolean canReplace() { return CAN_REPLACE; }

    private static boolean inspect() {
        try {
            var owners = new ArrayList<String>();
            for (var method : OreFeature.class.getDeclaredMethods()) {
                var merged = method.getDeclaredAnnotation(MixinMerged.class);
                if (merged != null) owners.add(merged.mixin());
            }
            if (knownOnly(owners)) return true;
            dev.kyoki.unbound.Unbound.LOGGER.info("Preserving ore callbacks for loaded handlers {}", owners);
            return false;
        } catch (LinkageError | RuntimeException | java.lang.annotation.AnnotationFormatError unavailable) {
            // Optional mod signature or unavailable metadata. Keep the original operation.
            dev.kyoki.unbound.Unbound.LOGGER.warn("Cannot inspect ore handlers, preserving original operations", unavailable);
            return false;
        }
    }

    static boolean knownOnly(Iterable<String> owners) {
        boolean host = false, height = false;
        for (String owner : owners) {
            switch (owner) {
                case "dev.kyoki.unbound.worldgen.mixin.OreFeatureHostMixin" -> host = true;
                case "dev.kyoki.unbound.worldgen.mixin.OreHeightWitnessMixin" -> height = true;
                case "dev.kyoki.unbound.perf.mixin.VeinTrialMixin" -> { } // Separate opt-in diagnostic.
                default -> { return false; }
            }
        }
        return host && height;
    }
}
