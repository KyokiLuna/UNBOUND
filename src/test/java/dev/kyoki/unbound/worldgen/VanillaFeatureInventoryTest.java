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
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.world.gen.feature.PlacedFeature;
import net.minecraft.world.gen.feature.RandomFeatureConfig;
import org.junit.jupiter.api.Test;

/** Compare built-in bootstrap and the legacy extension selector to the shipped 1.20.1 data.
 * This is a registration control. Fabric modifications and generated blocks need live worlds. */
class VanillaFeatureInventoryTest {
    @Test void accountForAllFiveNetherBiomesAndEveryDeltaPlacement() {
        var lookup = WorldgenSampling.registries();
        var biomes = lookup.getWrapperOrThrow(RegistryKeys.BIOME);
        var sources = List.of(biomes.getOrThrow(BiomeKeys.NETHER_WASTES), biomes.getOrThrow(BiomeKeys.BASALT_DELTAS),
                biomes.getOrThrow(BiomeKeys.SOUL_SAND_VALLEY), biomes.getOrThrow(BiomeKeys.CRIMSON_FOREST),
                biomes.getOrThrow(BiomeKeys.WARPED_FOREST));
        var registry = lookup.getWrapperOrThrow(RegistryKeys.PLACED_FEATURE).streamEntries().toList();
        var raw = DimensionGenerationProfileTest.generator("nether");
        var previous = ExtensionOreGeneration.discover(raw.forStorage(false, NetherExtensions.FUNGI), sources);
        var generator = raw.forStorage(false, NetherExtensions.DELTAS);
        var plan = ExtensionOreGeneration.discover(generator, sources);
        assertEquals(previous, plan.stream().filter(previous::contains).toList());
        var additions = plan.stream().filter(r -> !previous.contains(r)).toList();
        assertEquals(List.of("delta", "small_basalt_columns", "large_basalt_columns", "basalt_blobs", "blackstone_blobs"),
                additions.stream().map(r -> r.id().getPath()).toList());
        for (var recipe : additions) {
            assertTrue(recipe.biomeFilter());
            assertEquals(recipe.step() == 4, recipe.scansSurface());
        }
        var report = ExtensionInventory.capture("unbound_test:all_nether", generator, sources, registry, plan);
        assertEquals(91, report.assignments().size());
        var gaps = new ArrayList<String>();
        for (var slot : report.assignments()) {
            var id = report.nodes().get(slot.node()).key();
            if (slot.recipe() == null) {
                assertNotNull(slot.reason());
                gaps.add(id);
            } else {
                assertEquals(id, slot.seedKey());
                if (additions.contains(plan.get(slot.recipe()))) assertEquals(1, slot.biome());
            }
        }
        assertEquals(List.of("minecraft:twisting_vines"), gaps);

        var fresh = raw.forStorage(false, NetherExtensions.TWISTING);
        var bound = ExtensionOreGeneration.discover(fresh, sources);
        assertEquals(plan, bound.stream().filter(plan::contains).toList());
        assertEquals(List.of("minecraft:twisting_vines"), bound.stream().filter(r -> !plan.contains(r))
                .map(r -> r.id().toString()).toList());
        var updated = ExtensionInventory.capture("unbound_test:all_nether", fresh, sources, registry, bound);
        assertEquals(91, updated.assignments().size());
        int twisting = 0;
        for (var slot : updated.assignments()) {
            assertNotNull(slot.recipe(), slot.reason());
            assertEquals(updated.nodes().get(slot.node()).key(), slot.seedKey());
            if (slot.seedKey().equals("minecraft:twisting_vines")) {
                assertEquals(4, slot.biome());
                assertEquals(9, slot.step());
                var recipe = bound.get(slot.recipe());
                assertTrue(recipe.vines() && recipe.writesAir() && recipe.biomeFilter());
                twisting++;
            }
        }
        assertEquals(1, twisting);
    }

    @Test void netherCheckerboardRetainsEveryPreviousRecipeAndAccountsForUnselectedSlots() {
        var lookup = WorldgenSampling.registries();
        var json = JsonParser.parseString("""
                {"settings":"minecraft:nether","checkerboard_generation":"quart_v1",
                 "biome_source":{"type":"minecraft:checkerboard","scale":0,
                 "biomes":["minecraft:nether_wastes","minecraft:crimson_forest","minecraft:soul_sand_valley"]}}
                """);
        var raw = LogicalChunkGenerator.CODEC.parse(net.minecraft.registry.RegistryOps.of(
                com.mojang.serialization.JsonOps.INSTANCE, lookup), json).result().orElseThrow();
        var registry = lookup.getWrapperOrThrow(RegistryKeys.PLACED_FEATURE).streamEntries().toList();
        var sources = raw.checkerboard().distinctBiomes();
        assertEquals(3, sources.size());
        List<ExtensionOreGeneration.Recipe> previous = List.of();
        var missing = new HashSet<>(List.of("minecraft:crimson_fungi", "minecraft:weeping_vines",
                "minecraft:patch_crimson_roots", "minecraft:crimson_forest_vegetation", "minecraft:basalt_pillar"));
        for (var revision : List.of(NetherExtensions.MUSHROOMS, NetherExtensions.FLORA, NetherExtensions.PILLARS, NetherExtensions.VINES, NetherExtensions.FUNGI, NetherExtensions.DELTAS, NetherExtensions.TWISTING, NetherExtensions.FORESTS)) {
            if (revision == NetherExtensions.FLORA)
                missing.removeAll(List.of("minecraft:patch_crimson_roots", "minecraft:crimson_forest_vegetation"));
            if (revision == NetherExtensions.PILLARS) missing.remove("minecraft:basalt_pillar");
            if (revision == NetherExtensions.VINES) missing.remove("minecraft:weeping_vines");
            if (revision == NetherExtensions.FUNGI) missing.remove("minecraft:crimson_fungi");
            var generator = raw.forStorage(false, revision);
            var plan = ExtensionOreGeneration.discover(generator, sources, ignored -> {});
            assertEquals(previous, plan.stream().filter(previous::contains).toList());
            previous = plan;
            var report = ExtensionInventory.capture("unbound_test:valley/board", generator, sources, registry, plan);
            assertEquals(53, report.assignments().size());
            var gaps = new ArrayList<String>();
            for (var slot : report.assignments()) {
                var key = report.nodes().get(slot.node()).key();
                if (slot.recipe() == null) {
                    assertNotNull(slot.reason());
                    gaps.add(key);
                } else {
                    assertEquals(key, slot.seedKey());
                    assertEquals(slot.step(), plan.get(slot.recipe()).step());
                }
            }
            assertEquals(missing, new HashSet<>(gaps));
            assertEquals(missing.size(), gaps.size());
        }
    }

    @Test void inventoryReconcilesEverySlotWithTheBoundPlanAndSeparatesNestedReferences() {
        var lookup = WorldgenSampling.registries();
        var generator = DimensionGenerationProfileTest.generator("overworld");
        assertTrue(generator.extensionInventory().isEmpty());
        var registry = lookup.getWrapperOrThrow(RegistryKeys.PLACED_FEATURE).streamEntries().toList();
        var biomes = lookup.getWrapperOrThrow(RegistryKeys.BIOME).streamEntries().toList();
        var plan = ExtensionOreGeneration.discover(generator, biomes);
        var report = ExtensionInventory.capture("example:deep", generator, biomes, registry, plan);
        assertEquals("example:deep", report.dimension());
        assertEquals(64, report.biomes().size());
        assertEquals(231, report.nodes().stream().filter(n -> n.key() != null).count());
        assertEquals(2491, report.assignments().size());
        int selected = 0;
        for (var slot : report.assignments()) {
            var biome = biomes.get(slot.biome());
            var entry = generator.getGenerationSettings(biome).getFeatures().get(slot.step()).get(slot.index());
            assertEquals(id(biome), report.biomes().get(slot.biome()));
            assertEquals(id(entry), report.nodes().get(slot.node()).key());
            if (slot.recipe() == null) {
                assertEquals("legacy ore-only policy", slot.reason());
            } else {
                var recipe = plan.get(slot.recipe());
                assertEquals(recipe.step(), slot.step());
                assertSame(entry.value(), recipe.placed());
                assertEquals(id(entry), slot.seedKey());
                assertNull(slot.reason());
                selected++;
            }
        }
        assertEquals(1330, selected);
        var selector = report.nodes().stream().filter(n -> n.implementation().equals("minecraft:random_selector"))
                .filter(n -> n.children().stream().anyMatch(e -> report.nodes().get(e.node()).key() == null))
                .findFirst().orElseThrow();
        assertTrue(selector.children().stream().anyMatch(e -> e.branch().equals("default")));
        assertThrows(UnsupportedOperationException.class, selector.children()::clear);
        assertThrows(UnsupportedOperationException.class, report.assignments()::clear);
        assertThrows(IllegalStateException.class, () -> ExtensionInventory.capture("example:deep",
                generator, biomes, registry, plan.subList(1, plan.size())));
        assertThrows(IllegalStateException.class, () -> ExtensionInventory.capture("example:deep",
                generator, biomes, List.of(), plan));
    }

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
