package dev.kyoki.unbound.pager.mc;

import dev.kyoki.unbound.worldgen.LogicalChunkGenerator;
import java.io.IOException;
import java.io.UncheckedIOException;
import net.minecraft.registry.RegistryKey;
import net.minecraft.world.World;
import net.minecraft.world.dimension.DimensionOptions;
import net.minecraft.world.level.storage.LevelStorage;

/** The explicit generator codec flag is persisted in new worlds; old generators default to legacy storage. */
public final class CanonicalStorageBootstrap {
    private CanonicalStorageBootstrap() { }
    public static void beforeEntityStorage(LevelStorage.Session session, RegistryKey<World> dimension, DimensionOptions options) {
        if (!(options.chunkGenerator() instanceof LogicalChunkGenerator generator) || !generator.pagedSections()) return;
        if (!dimension.getValue().getNamespace().equals(UnboundDimensions.NAMESPACE))
            throw new IllegalStateException("Canonical sections require an UNBOUND logical dimension");
        var type = options.dimensionTypeEntry().value();
        try { UnboundStorage.enableCanonicalSections(session.getWorldDirectory(dimension), type.minY(), type.height()); }
        catch (IOException failure) { throw new UncheckedIOException("Cannot open explicitly paged world " + dimension.getValue(), failure); }
    }
}
