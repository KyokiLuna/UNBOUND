package dev.kyoki.unbound.pager.mc;

import dev.kyoki.unbound.Unbound;
import dev.kyoki.unbound.frame.RebaseEngine;
import dev.kyoki.unbound.worldgen.NoiseDimensionAdapter;
import dev.kyoki.unbound.spatial.CoordinateIdentity;
import dev.kyoki.unbound.worldgen.LogicalChunkGenerator;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.registry.RegistryKey;
import net.minecraft.world.World;
import net.minecraft.world.dimension.DimensionOptions;
import net.minecraft.world.level.storage.LevelStorage;
import net.minecraft.world.gen.chunk.ChunkGenerator;

/** Selects the dimension's storage policies from its decoded generator before any pager opens. */
public final class CanonicalStorageBootstrap {
    private CanonicalStorageBootstrap() { }
    public static void reset() {
        UnboundDimensions.reset();
        SectionStorageFormat.reset();
    }

    public static ChunkGenerator beforeEntityStorage(LevelStorage.Session session, RegistryKey<World> dimension, DimensionOptions options) {
        return beforeEntityStorage(session.getWorldDirectory(dimension), dimension, options);
    }

    static synchronized ChunkGenerator beforeEntityStorage(Path directory, RegistryKey<World> dimension, DimensionOptions options) {
        try {
            var authored = options.chunkGenerator();
            if (RebaseEngine.isUnbound(dimension, authored)) {
                if (RebaseEngine.LIMBO.equals(dimension))
                    throw new IllegalStateException("Cannot enroll the rebase parking dimension");
                bind(directory, dimension, options, authored, "");
                return authored;
            }
            if (RebaseEngine.LIMBO.equals(dimension)) {
                bind(directory, dimension, options, authored, "");
                return authored;
            }
            String reason = "existing data requires explicit migration";
            if (!Files.notExists(directory.resolve(UnboundDimensions.OWNER)) || UnboundDimensions.fresh(directory)) {
                var candidate = NoiseDimensionAdapter.select(dimension.getValue(), options);
                if (candidate.generator() != null) {
                    bind(directory, dimension, options, candidate.generator(), candidate.policy());
                    Unbound.LOGGER.info("UNBOUND enrolled {} with {}", dimension.getValue(), candidate.policy().lines().findFirst().orElseThrow());
                    return candidate.generator();
                }
                reason = candidate.reason();
            }
            bind(directory, dimension, options, authored, "");
            Unbound.LOGGER.warn("UNBOUND dimension {} remains bounded ({}): {}", dimension.getValue(),
                    authored.getClass().getName(), reason);
            return authored;
        } catch (IOException failure) {
            throw new UncheckedIOException("Cannot open UNBOUND storage for " + dimension.getValue(), failure);
        }
    }

    private static void bind(Path directory, RegistryKey<World> dimension, DimensionOptions options,
            ChunkGenerator actual, String policy) throws IOException {
        boolean logical = RebaseEngine.isUnbound(dimension, actual);
        UnboundDimensions.bind(directory, dimension.getValue(), logical, policy, () -> {
            if (!logical) return;
            var generator = actual instanceof LogicalChunkGenerator selected ? selected : null;
            var identity = generator == null ? CoordinateIdentity.LEGACY : generator.coordinateIdentity();
            if (!policy.isEmpty()) SectionStorageFormat.requireNoNativeRegions(directory);
            CoordinateIdentityStorage.enroll(directory, identity, !policy.isEmpty());
            var type = options.dimensionTypeEntry().value();
            if (generator != null && generator.pagedSections()) {
                SectionStorageFormat.enable(directory, type.minY(), type.height(), identity);
            } else if (identity == CoordinateIdentity.COMPACT_NUMERIC) {
                SectionStorageFormat.enableCompactSlabs(directory, type.minY(), type.height());
            } else {
                SectionStorageFormat.requireNoNativeRegions(directory);
            }
        });
    }
}
