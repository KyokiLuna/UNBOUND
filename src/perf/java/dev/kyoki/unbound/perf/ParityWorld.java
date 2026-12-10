package dev.kyoki.unbound.perf;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.kyoki.unbound.frame.RebaseEngine;
import dev.kyoki.unbound.pager.mc.CoordinateIdentityStorage;
import dev.kyoki.unbound.spatial.CoordinateIdentity;
import dev.kyoki.unbound.worldgen.LogicalChunkGenerator;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Identifier;
import net.minecraft.world.World;
import net.minecraft.world.gen.chunk.NoiseChunkGenerator;

/** Records the actual launch profile once per benchmark world, before its measured requests. */
public final class ParityWorld {
    private static final int TALL_BOTTOM = -2032;
    private static final int TALL_HEIGHT = 4064;
    private static final int COMPACT_SLAB_VERSION = 4;

    private ParityWorld() { }

    public static RegistryKey<World> key(String profile, boolean unbound) {
        return RegistryKey.of(RegistryKeys.WORLD, unbound
                ? new Identifier("unbound", "perf_launch_" + profile)
                : new Identifier("unbound_vanilla_perf", profile));
    }

    public static JsonObject describe(ServerWorld world, String profile, boolean unbound) {
        require(world.getRegistryKey().equals(key(profile, unbound)), "wrong benchmark dimension");
        var generator = world.getChunkManager().getChunkGenerator();
        JsonObject result = new JsonObject();
        result.addProperty("dimension", world.getRegistryKey().getValue().toString());
        result.addProperty("seed", world.getSeed());
        result.addProperty("generator_class", generator.getClass().getName());
        result.addProperty("min_y", world.getBottomY());
        result.addProperty("height", world.getHeight());

        String settings;
        if (unbound) {
            require(generator instanceof LogicalChunkGenerator, "expected the production logical generator");
            var logical = (LogicalChunkGenerator)generator;
            settings = logical.settings().getKey().orElseThrow().getValue().toString();
            require(world.getBottomY() == TALL_BOTTOM && world.getHeight() == TALL_HEIGHT,
                    "expected the shipping tall window [-2032,2032)");
            require(logical.coordinateIdentity() == CoordinateIdentity.COMPACT_NUMERIC && !logical.pagedSections(),
                    "expected the shipping compact nonpaged generator");
            var directory = RebaseEngine.dimensionDir(world.getServer(), world.getRegistryKey());
            try {
                var identity = CoordinateIdentityStorage.open(directory);
                var layout = JsonParser.parseString(Files.readString(directory.resolve("unbound-sections.json"))).getAsJsonObject();
                int format = layout.get("format").getAsBigDecimal().intValueExact();
                require(identity == logical.coordinateIdentity() && format == COMPACT_SLAB_VERSION
                                && layout.get("bottomY").getAsBigDecimal().intValueExact() == world.getBottomY()
                                && layout.get("height").getAsBigDecimal().intValueExact() == world.getHeight()
                                && Files.isDirectory(directory.resolve("unbound-slabs-v4").resolve("region")),
                        "expected an open compact slab owner matching the shipping window");
                result.addProperty("coordinate_identity", identity.serializedName());
                result.addProperty("slab_storage_format", format);
            } catch (IOException failure) {
                throw new UncheckedIOException("Could not attest the parity storage layout for " + directory, failure);
            }
        } else {
            require(generator.getClass() == NoiseChunkGenerator.class,
                    "expected vanilla's native noise generator");
            settings = ((NoiseChunkGenerator)generator).getSettings().getKey().orElseThrow().getValue().toString();
        }
        require(settings.equals(profile.equals("normal") ? "minecraft:overworld" : "minecraft:" + profile),
                "generator settings differ from the requested profile " + profile);
        return result;
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }
}
