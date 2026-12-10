package dev.kyoki.unbound.pager.mc;

import dev.kyoki.unbound.spatial.CoordinateIdentity;
import dev.kyoki.unbound.worldgen.LogicalChunkGenerator;
import java.io.IOException;
import java.io.UncheckedIOException;
import net.minecraft.registry.RegistryKey;
import net.minecraft.world.World;
import net.minecraft.world.dimension.DimensionOptions;
import net.minecraft.world.level.storage.LevelStorage;

/** Selects the dimension's storage policies from its decoded generator before any pager opens. */
public final class CanonicalStorageBootstrap {
    private CanonicalStorageBootstrap() { }
    public static void beforeEntityStorage(LevelStorage.Session session, RegistryKey<World> dimension, DimensionOptions options) {
        var generator = options.chunkGenerator() instanceof LogicalChunkGenerator logical ? logical : null;
        var identity = generator == null ? CoordinateIdentity.LEGACY : generator.coordinateIdentity();
        boolean paged = generator != null && generator.pagedSections();
        if (!dimension.getValue().getNamespace().equals(UnboundDimensions.NAMESPACE)) {
            if (paged || identity != CoordinateIdentity.LEGACY) {
                throw new IllegalStateException("Explicit pager policies require an UNBOUND logical dimension");
            }
            return;
        }
        if (identity == CoordinateIdentity.COMPACT_NUMERIC && !paged) {
            throw new IllegalStateException("Compact numeric coordinates require canonical sections for " + dimension.getValue());
        }
        var directory = session.getWorldDirectory(dimension);
        try {
            CoordinateIdentityStorage.enroll(directory, identity);
            if (paged) {
                var type = options.dimensionTypeEntry().value();
                SectionStorageFormat.enable(directory, type.minY(), type.height(), identity);
            }
        } catch (IOException failure) {
            throw new UncheckedIOException("Cannot open UNBOUND storage for " + dimension.getValue(), failure);
        }
    }
}
