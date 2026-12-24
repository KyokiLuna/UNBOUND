package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import net.minecraft.registry.Registries;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.world.gen.feature.PlacedFeature;
import net.minecraft.world.gen.feature.RandomFeatureConfig;
import org.junit.jupiter.api.Test;

/** Compare built-in bootstrap and the legacy extension selector to the shipped 1.20.1 data.
 * This is a registration control. Fabric modifications and generated blocks need live worlds. */
class VanillaFeatureInventoryTest {
    private static JsonObject data(String registry, String id) throws IOException {
        assertTrue(id.startsWith("minecraft:"), id);
        String path = "/data/minecraft/worldgen/" + registry + "/" + id.substring("minecraft:".length()) + ".json";
        try (var stream = VanillaFeatureInventoryTest.class.getResourceAsStream(path)) {
            assertNotNull(stream, path);
            return JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    private static String id(RegistryEntry<?> entry) {
        return entry.getKey().orElseThrow().getValue().toString();
    }

    private static void branch(Map<String, List<String>> parents, RegistryEntry<PlacedFeature> child, String path) {
        // An inline feature has no registered placement ID. Never assign it another entry's ID by value.
        child.getKey().ifPresent(key -> parents.computeIfAbsent(key.getValue().toString(),
                ignored -> new ArrayList<>()).add(path));
    }

    private static String paths(Map<String, List<String>> map, String name) {
        return map.getOrDefault(name, List.of("-")).stream().sorted().collect(Collectors.joining(","));
    }

    @Test void everyVanillaAssignmentRetainsItsStageOrderAndOreIdentity() throws IOException {
        var lookup = WorldgenSampling.registries();
        var configuredTypes = new HashMap<String, String>();
        var selectors = new HashMap<String, List<String>>();
        for (var entry : lookup.getWrapperOrThrow(RegistryKeys.CONFIGURED_FEATURE).streamEntries().toList()) {
            String key = id(entry);
            String type = data("configured_feature", key).get("type").getAsString();
            assertEquals(type, Registries.FEATURE.getId(entry.value().feature()).toString(), key);
            assertNull(configuredTypes.put(key, type), key);
            if (type.equals("minecraft:random_selector")) {
                var config = assertInstanceOf(RandomFeatureConfig.class, entry.value().config(), key);
                branch(selectors, config.defaultFeature, key + "@default");
                for (int index = 0; index < config.features.size(); index++)
                    branch(selectors, config.features.get(index).feature, key + "@" + index);
            }
        }
        assertEquals(194, configuredTypes.size());
        assertEquals(25, selectors.size());

        var placedTypes = new HashMap<String, String>();
        var names = new IdentityHashMap<PlacedFeature, String>();
        var definitions = new HashMap<String, String>();
        for (var entry : lookup.getWrapperOrThrow(RegistryKeys.PLACED_FEATURE).streamEntries().toList()) {
            String key = id(entry);
            var placed = entry.value();
            String configured = id(placed.feature());
            assertTrue(configuredTypes.containsKey(configured), configured);
            assertNull(placedTypes.put(key, configuredTypes.get(configured)), key);
            assertNull(names.put(placed, key), key);
            String modifiers = placed.placementModifiers().stream()
                    .map(m -> Registries.PLACEMENT_MODIFIER_TYPE.getId(m.getType()).toString())
                    .collect(Collectors.joining(","));
            definitions.put(key, String.join("\t", key, configured, configuredTypes.get(configured),
                    modifiers.isEmpty() ? "-" : modifiers));
        }
        assertEquals(231, placedTypes.size());

        // Supply each biome independently, including biomes the stock extension terrain never selects.
        // A registration in a different biome must not add a recipe to the one under test.
        var generator = DimensionGenerationProfileTest.generator("overworld");
        assertTrue(generator.extensionPlacements().isEmpty(), "unbound sampler has no finalized world plan");
        var assigned = new HashMap<String, List<String>>();
        var ores = new HashSet<String>();
        var patches = new HashSet<String>();
        int assignments = 0, oreAssignments = 0;
        var biomes = lookup.getWrapperOrThrow(RegistryKeys.BIOME).streamEntries().toList();
        assertEquals(64, biomes.size());
        for (var biome : biomes) {
            String key = id(biome);
            var expected = data("biome", key).getAsJsonArray("features");
            var actual = generator.getGenerationSettings(biome).getFeatures();
            assertEquals(expected.size(), actual.size(), key);
            var expectedOres = new ArrayList<String>();
            var expectedSteps = new ArrayList<Integer>();
            for (int step = 0; step < expected.size(); step++) {
                var stage = expected.get(step).getAsJsonArray();
                assertEquals(stage.size(), actual.get(step).size(), key + " step " + step);
                for (int index = 0; index < stage.size(); index++) {
                    String name = stage.get(index).getAsString();
                    var reference = actual.get(step).get(index);
                    assertEquals(name, id(reference), key + " step " + step + " index " + index);
                    assertEquals(name, names.get(reference.value()), key);
                    assignments++;
                    assigned.computeIfAbsent(name, ignored -> new ArrayList<>()).add(key + "@" + step + "." + index);
                    switch (placedTypes.get(name)) {
                        case "minecraft:ore", "minecraft:scattered_ore" -> {
                            expectedOres.add(name);
                            expectedSteps.add(step);
                            ores.add(name);
                        }
                        case "minecraft:random_patch" -> patches.add(name);
                    }
                }
            }
            var selected = ExtensionOreGeneration.discover(generator, List.of(biome));
            assertEquals(expectedOres, selected.stream().map(recipe -> names.get(recipe.placed())).toList(), key);
            assertEquals(expectedOres, selected.stream().map(recipe -> recipe.id().toString()).toList(), key);
            assertEquals(expectedSteps, selected.stream().map(ExtensionOreGeneration.Recipe::step).toList(), key);
            assertThrows(UnsupportedOperationException.class, selected::clear);
            assertTrue(selected.stream().allMatch(ExtensionOreGeneration.Recipe::biomeFilter), key);
            oreAssignments += expectedOres.size();
        }
        assertEquals(2491, assignments);
        assertEquals(189, assigned.size());
        assertEquals(1330, oreAssignments);
        assertEquals(39, ores.size());
        assertEquals(40, patches.size());
        assertTrue(placedTypes.keySet().containsAll(selectors.keySet()));
        try (var input = VanillaFeatureInventoryTest.class.getResourceAsStream("/golden/vanilla-features-1.20.1.tsv")) {
            assertNotNull(input);
            for (String row : new String(input.readAllBytes(), StandardCharsets.UTF_8).lines().skip(1).toList()) {
                String key = row.substring(0, row.indexOf('\t'));
                String definition = definitions.remove(key);
                assertNotNull(definition, key);
                assertEquals(row, String.join("\t", definition, paths(assigned, key), paths(selectors, key)), key);
            }
            assertTrue(definitions.isEmpty(), definitions.keySet().toString());
        }
    }
}
