package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.Codec;
import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.spatial.SpaceId;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.RegistryOps;
import net.minecraft.world.biome.BiomeKeys;
import org.junit.jupiter.api.Test;

class FixedExtensionTest {
    private JsonObject fresh() throws Exception {
        try (var in = getClass().getResourceAsStream("/data/minecraft/worldgen/world_preset/single_biome_surface.json")) {
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject()
                    .getAsJsonObject("dimensions").getAsJsonObject("unbound:overworld").getAsJsonObject("generator");
        }
    }

    @Test void newAndSavedSingleBiomePresetsKeepDifferentPoliciesAcrossCodecRoundTrip() throws Exception {
        var lookup = WorldgenSampling.registries();
        var ops = RegistryOps.of(JsonOps.INSTANCE, lookup);
        var json = fresh();
        for (boolean legacy : new boolean[]{false, true}) {
            if (legacy) json.remove("extension_generation");
            var generator = LogicalChunkGenerator.CODEC.parse(ops, json).result().orElseThrow();
            var saved = LogicalChunkGenerator.CODEC.encodeStart(ops, generator).result().orElseThrow().getAsJsonObject();
            assertEquals(!legacy, saved.has("extension_generation"));
            if (!legacy) assertEquals("fixed_v1", saved.get("extension_generation").getAsString());
            var reopened = LogicalChunkGenerator.CODEC.parse(ops, saved).result().orElseThrow();
            reopened.initializeSampling(lookup.getWrapperOrThrow(RegistryKeys.NOISE_PARAMETERS), 31);
            var context = reopened.context(FrameState.zero(new SpaceId("unbound:overworld")));
            var biomes = new net.minecraft.registry.SimpleRegistry<>(RegistryKeys.BIOME, com.mojang.serialization.Lifecycle.stable());
            lookup.getWrapperOrThrow(RegistryKeys.BIOME).streamEntries().forEach(entry ->
                    net.minecraft.registry.Registry.register(biomes, entry.registryKey(), entry.value()));
            var query = new LogicalBiomeQueries(context, biomes);
            assertTrue(query.sample(0, 16, 0).matchesKey(BiomeKeys.PLAINS));
            assertEquals(!legacy, query.sample(0, -32, 0).matchesKey(BiomeKeys.PLAINS));
            assertTrue(query.sample(0, 90, 0).matchesKey(BiomeKeys.THE_VOID));
        }
    }

    @Test void generatorTypeDispatchKeepsTheInlineSaveFormat() throws Exception {
        var ops = RegistryOps.of(JsonOps.INSTANCE, WorldgenSampling.registries());
        Codec<LogicalChunkGenerator> dispatch = Codec.STRING.dispatchStable(
                generator -> "unbound:logical", key -> LogicalChunkGenerator.CODEC);
        var json = fresh();
        for (boolean legacy : new boolean[]{false, true}) {
            if (legacy) json.remove("extension_generation");
            var parsed = dispatch.parse(ops, json).result().orElseThrow();
            var saved = dispatch.encodeStart(ops, parsed).result().orElseThrow().getAsJsonObject();
            assertTrue(saved.has("biome_source"));
            assertEquals(!legacy, saved.has("extension_generation"));
            assertFalse(saved.has("value"));
        }
    }

    @Test void oreMergeIsVersionedIndependentlyOfExtensionBiomes() throws Exception {
        var ops = RegistryOps.of(JsonOps.INSTANCE, WorldgenSampling.registries());
        var json = fresh();
        for (boolean enabled : new boolean[]{true, false}) {
            if (!enabled) json.remove("feature_merge");
            var parsed = LogicalChunkGenerator.CODEC.parse(ops, json).result().orElseThrow();
            assertEquals(enabled, parsed.checkOreHosts());
            var saved = LogicalChunkGenerator.CODEC.encodeStart(ops, parsed).result().orElseThrow().getAsJsonObject();
            assertEquals(enabled, saved.has("feature_merge"));
            if (enabled) assertEquals("ore_hosts_v1", saved.get("feature_merge").getAsString());
            assertTrue(saved.has("extension_generation"));
            assertEquals(enabled, LogicalChunkGenerator.CODEC.parse(ops, saved).result().orElseThrow().checkOreHosts());
        }
        json.addProperty("feature_merge", "unknown");
        assertTrue(LogicalChunkGenerator.CODEC.parse(ops, json).error().isPresent());
        json.addProperty("feature_merge", 1);
        assertTrue(LogicalChunkGenerator.CODEC.parse(ops, json).error().isPresent());
    }

    @Test void doNotReplaceASkyIslandOrMultiNoiseProfileWithOneBiome() throws Exception {
        var ops = RegistryOps.of(JsonOps.INSTANCE, WorldgenSampling.registries());
        var json = fresh();
        json.addProperty("preset", "normal");
        assertTrue(LogicalChunkGenerator.CODEC.parse(ops, json).error().isPresent());
        json = fresh();
        json.add("biome_source", JsonParser.parseString("""
                {"type":"minecraft:multi_noise","preset":"minecraft:overworld"}
                """));
        assertTrue(LogicalChunkGenerator.CODEC.parse(ops, json).error().isPresent());
    }

    @Test void unknownOrMalformedExtensionVersionsNeverSelectOldGeneration() throws Exception {
        var ops = RegistryOps.of(JsonOps.INSTANCE, WorldgenSampling.registries());
        var json = fresh();
        json.addProperty("extension_generation", "future");
        assertTrue(LogicalChunkGenerator.CODEC.parse(ops, json).error().isPresent());
        json.addProperty("extension_generation", 1);
        assertTrue(LogicalChunkGenerator.CODEC.parse(ops, json).error().isPresent());
    }
}
