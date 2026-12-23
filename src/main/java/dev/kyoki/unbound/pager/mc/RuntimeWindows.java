package dev.kyoki.unbound.pager.mc;

import com.mojang.serialization.Lifecycle;
import dev.kyoki.unbound.Unbound;
import dev.kyoki.unbound.spatial.FrameConstants;
import java.util.Map;
import java.util.TreeMap;
import net.minecraft.registry.MutableRegistry;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.util.Identifier;
import net.minecraft.world.World;
import net.minecraft.world.dimension.DimensionOptions;
import net.minecraft.world.dimension.DimensionType;
import net.minecraft.world.gen.chunk.FlatChunkGenerator;
import net.minecraft.world.gen.chunk.NoiseChunkGenerator;

/** Registered physical windows are visible to the join and respawn codecs. Authored types stay intact. */
public final class RuntimeWindows {
    public interface Origin {
        DimensionType unbound$windowSource();
        void unbound$setWindowSource(DimensionType source);
    }

    private static final int HALF = FrameConstants.Y_WINDOW_HALF_BLOCKS;
    private final Map<Identifier, DimensionType> sources = new TreeMap<>();

    private static RegistryKey<DimensionType> key(Identifier type) {
        return RegistryKey.of(RegistryKeys.DIMENSION_TYPE,
                new Identifier("unbound", "window_v1/" + type.getNamespace() + "/" + type.getPath()));
    }

    private static DimensionType expand(DimensionType source) {
        return new DimensionType(source.fixedTime(), source.hasSkyLight(), source.hasCeiling(), source.ultrawarm(),
                source.natural(), source.coordinateScale(), source.bedWorks(), source.respawnAnchorWorks(),
                -HALF, 2 * HALF, 2 * HALF, source.infiniburn(), source.effects(), source.ambientLight(), source.monsterSettings());
    }

    public void collect(Identifier id, DimensionType type) {
        if (type.height() != 2 * HALF || type.minY() != -HALF) sources.put(id, type);
    }

    /** Append after all authored IDs, before freeze. This instance belongs to one load invocation. */
    public void append(MutableRegistry<DimensionType> types) {
        sources.forEach((id, source) -> {
            var target = key(id);
            if (types.containsId(target.getValue())) {
                Unbound.LOGGER.warn("UNBOUND cannot register window for {} because {} already exists", id, target.getValue());
                return;
            }
            var window = expand(source);
            ((Origin)(Object)window).unbound$setWindowSource(source);
            types.add(target, window, Lifecycle.stable());
        });
    }

    static DimensionOptions resolve(RegistryKey<World> dimension, DimensionOptions authored, Registry<DimensionType> types) {
        if (types == null) return authored;
        // Native primary, portal and dragon controllers require their own hand-off before swapping their type.
        if (dimension == World.OVERWORLD || dimension == World.NETHER || dimension == World.END) return authored;
        var entry = authored.dimensionTypeEntry();
        var source = entry.value();
        if (source.height() == 2 * HALF && source.minY() == -HALF) return authored;
        if (authored.chunkGenerator() instanceof NoiseChunkGenerator noise) {
            var shape = noise.getSettings().value().generationShapeConfig();
            if (source.minY() > shape.minimumY() || source.minY() + source.height() < shape.minimumY() + shape.height())
                return authored; // A deliberately clipped source cannot be widened under the full-band adapter.
        } else if (authored.chunkGenerator().getClass() != FlatChunkGenerator.class) return authored;
        var id = entry.getKey().orElse(null);
        if (id == null || types.get(id) != source) return authored;
        var target = types.getEntry(key(id.getValue())).orElse(null);
        if (target == null || ((Origin)(Object)target.value()).unbound$windowSource() != source) return authored;
        return new DimensionOptions(target, authored.chunkGenerator());
    }
}
