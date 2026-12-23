package dev.kyoki.unbound.pager.mc;

import dev.kyoki.unbound.spatial.CoordinateIdentity;
import dev.kyoki.unbound.worldgen.LogicalChunkGenerator;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import net.minecraft.registry.RegistryKey;
import net.minecraft.world.World;
import net.minecraft.world.dimension.DimensionOptions;
import net.minecraft.world.level.storage.LevelStorage;

/** Selects the dimension's storage policies from its decoded generator before any pager opens. */
public final class CanonicalStorageBootstrap {
    private CanonicalStorageBootstrap() { }
    public static void reset() {
        UnboundDimensions.reset();
        SectionStorageFormat.reset();
    }

    public static void beforeEntityStorage(LevelStorage.Session session, RegistryKey<World> dimension, DimensionOptions options) {
        beforeEntityStorage(session.getWorldDirectory(dimension), dimension, options);
    }

    static void beforeEntityStorage(Path directory, RegistryKey<World> dimension, DimensionOptions options) {
        var generator = options.chunkGenerator() instanceof LogicalChunkGenerator logical ? logical : null;
        var identity = generator == null ? CoordinateIdentity.LEGACY : generator.coordinateIdentity();
        boolean paged = generator != null && generator.pagedSections();
        boolean logical = dimension.getValue().getNamespace().equals(UnboundDimensions.NAMESPACE);
        if (generator != null && !logical)
            throw new IllegalStateException("Missing logical frame enrollment for " + dimension.getValue()
                    + ". Refusing native storage for a logical generator.");
        try {
            UnboundDimensions.bind(directory, dimension.getValue(), logical, () -> {
                if (!logical) return;
                CoordinateIdentityStorage.enroll(directory, identity);
                var type = options.dimensionTypeEntry().value();
                if (paged) {
                    SectionStorageFormat.enable(directory, type.minY(), type.height(), identity);
                } else if (identity == CoordinateIdentity.COMPACT_NUMERIC) {
                    SectionStorageFormat.enableCompactSlabs(directory, type.minY(), type.height());
                } else {
                    SectionStorageFormat.requireNoNativeRegions(directory);
                }
            });
        } catch (IOException failure) {
            throw new UncheckedIOException("Cannot open UNBOUND storage for " + dimension.getValue(), failure);
        }
    }
}
