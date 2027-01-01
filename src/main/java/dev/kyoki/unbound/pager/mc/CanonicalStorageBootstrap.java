package dev.kyoki.unbound.pager.mc;

import com.mojang.serialization.JsonOps;
import dev.kyoki.unbound.Unbound;
import dev.kyoki.unbound.frame.RebaseEngine;
import dev.kyoki.unbound.worldgen.DimensionAdapter;
import dev.kyoki.unbound.spatial.CoordinateIdentity;
import dev.kyoki.unbound.worldgen.LogicalChunkGenerator;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.registry.DynamicRegistryManager;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.RegistryKey;
import net.minecraft.world.SaveProperties;
import net.minecraft.world.World;
import net.minecraft.world.level.storage.LevelStorage;
import net.minecraft.world.dimension.DimensionOptions;
import net.minecraft.world.dimension.DimensionType;
import net.minecraft.world.gen.chunk.ChunkGenerator;

/** Selects the dimension's storage policies from its decoded generator before any pager opens. */
public final class CanonicalStorageBootstrap {
    private CanonicalStorageBootstrap() { }
    public static void reset() {
        UnboundDimensions.reset();
        SectionStorageFormat.reset();
    }

    static ChunkGenerator beforeEntityStorage(Path directory, RegistryKey<World> dimension, DimensionOptions options) {
        return beforeWorld(directory, dimension, options, null).chunkGenerator();
    }

    public static DimensionOptions openWorld(LevelStorage.Session session, SaveProperties properties,
            RegistryKey<World> dimension, DimensionOptions options, DynamicRegistryManager manager) {
        var scope = (PrimaryCreation.Session)session;
        boolean primary = dimension == World.OVERWORLD;
        if (primary) scope.unbound$setLogicalPrimary(null);
        var types = manager.get(RegistryKeys.DIMENSION_TYPE);
        requireCurrentType(dimension, options, types);
        var creation = primary ? scope.unbound$takeCreation() : null;
        var result = beforeWorld(session.getWorldDirectory(dimension), dimension, options,
                types, manager,
                creation != null && creation.matches(properties) ? creation : null, scope.unbound$hasLogicalPrimary(properties));
        if (primary && RebaseEngine.isUnbound(dimension, result.chunkGenerator()))
            scope.unbound$setLogicalPrimary(properties);
        return result;
    }

    public static DimensionOptions openWorld(Path directory, RegistryKey<World> dimension,
            DimensionOptions options, DynamicRegistryManager manager) {
        var types = manager.get(RegistryKeys.DIMENSION_TYPE);
        requireCurrentType(dimension, options, types);
        return beforeWorld(directory, dimension, options, types, manager, null, false);
    }

    public static DimensionOptions beforeWorld(Path directory, RegistryKey<World> dimension,
            DimensionOptions options, Registry<DimensionType> types) {
        if (types != null) requireCurrentType(dimension, options, types);
        return beforeWorld(directory, dimension, options, types, null, null, false);
    }

    // World uses the entry's value locally but sends its key to clients. Validate
    // even already-tall types before taking creation evidence or binding storage.
    private static void requireCurrentType(RegistryKey<World> dimension, DimensionOptions options,
            Registry<DimensionType> types) {
        var entry = options.dimensionTypeEntry();
        var key = entry.getKey().orElseThrow(() -> new IllegalStateException(
                "Cannot open " + dimension.getValue() + " with an unregistered dimension type"));
        if (types.getEntry(key).orElse(null) != entry)
            throw new IllegalStateException("Cannot open " + dimension.getValue() + " with dimension type "
                    + key.getValue() + " from outside the active registry");
    }

    private static synchronized DimensionOptions beforeWorld(Path directory, RegistryKey<World> dimension,
            DimensionOptions options, Registry<DimensionType> types, DynamicRegistryManager manager,
            PrimaryCreation creation, boolean logicalPrimary) {
        try {
            var authored = options.chunkGenerator();
            if (RebaseEngine.isUnbound(dimension, authored)) {
                if (RebaseEngine.LIMBO.equals(dimension))
                    throw new IllegalStateException("Cannot enroll the rebase parking dimension");
                var resolved = bind(directory, dimension, options, authored, "", creation);
                return resolved == authored ? options : new DimensionOptions(options.dimensionTypeEntry(), resolved);
            }
            if (RebaseEngine.LIMBO.equals(dimension)) {
                bind(directory, dimension, options, authored, "", creation);
                return options;
            }
            String reason = "existing data requires explicit migration";
            if (!Files.notExists(directory.resolve(UnboundDimensions.OWNER)) || UnboundDimensions.fresh(directory, dimension.getValue(), creation)) {
                // A short native endpoint can join only the same live save's enrolled primary.
                boolean unpaired = (dimension == World.NETHER || dimension == World.END) && !logicalPrimary;
                var window = unpaired ? options : RuntimeWindows.resolve(dimension, options, types);
                var candidate = DimensionAdapter.select(dimension, options, window, manager);
                if (candidate.generator() != null) {
                    String policy = candidate.policy();
                    if (window != options) {
                        var type = options.dimensionTypeEntry();
                        policy += "source_v1 " + type.getKey().orElseThrow().getValue() + "\n"
                                + DimensionType.CODEC.encodeStart(JsonOps.INSTANCE, type.value())
                                        .result().orElseThrow() + "\n";
                    }
                    var resolved = bind(directory, dimension, window, candidate.generator(), policy, creation);
                    Unbound.LOGGER.info("UNBOUND enrolled {} with {}", dimension.getValue(), candidate.policy().lines().findFirst().orElseThrow());
                    return new DimensionOptions(window.dimensionTypeEntry(), resolved);
                }
                reason = dimension == World.OVERWORLD && dev.kyoki.unbound.gameplay.UnboundPresets.isBootstrap(authored)
                        ? "bundled startup generator requires primary hand-off"
                        : unpaired ? "native " + dimension.getValue() + " requires a logical primary in this save" : candidate.reason();
            }
            bind(directory, dimension, options, authored, "", creation);
            Unbound.LOGGER.warn("UNBOUND dimension {} remains bounded ({}): {}", dimension.getValue(),
                    authored.getClass().getName(), reason);
            return options;
        } catch (IOException failure) {
            throw new UncheckedIOException("Cannot open UNBOUND storage for " + dimension.getValue(), failure);
        }
    }

    private static ChunkGenerator bind(Path directory, RegistryKey<World> dimension, DimensionOptions options,
            ChunkGenerator actual, String policy, PrimaryCreation creation) throws IOException {
        boolean logical = RebaseEngine.isUnbound(dimension, actual);
        var generator = actual instanceof LogicalChunkGenerator selected ? selected : null;
        boolean nether = generator != null && generator.verticalProfile() == dev.kyoki.unbound.spatial.VerticalTerrain.Profile.NETHER;
        return UnboundDimensions.bind(directory, dimension.getValue(), logical, policy, generator != null, nether, creation, generation -> {
            if (generator == null) return actual;
            boolean packaged = generation.density() == UnboundDimensions.Density.PACKAGED_V11;
            if (packaged)
                Unbound.LOGGER.warn("Preserving packaged v11 density for {} at {}", dimension.getValue(), directory);
            return generator.forStorage(packaged, generation.extensions());
        }, () -> {
            if (!logical) return;
            var identity = generator == null ? CoordinateIdentity.LEGACY : generator.coordinateIdentity();
            SectionStorageFormat.requireNoNativeRegions(directory);
            CoordinateIdentityStorage.enroll(directory, identity, generator != null);
            var type = options.dimensionTypeEntry().value();
            if (generator != null && generator.pagedSections()) {
                SectionStorageFormat.enable(directory, type.minY(), type.height(), identity);
            } else if (identity == CoordinateIdentity.COMPACT_NUMERIC) {
                SectionStorageFormat.enableCompactSlabs(directory, type.minY(), type.height());
            }
        });
    }
}
