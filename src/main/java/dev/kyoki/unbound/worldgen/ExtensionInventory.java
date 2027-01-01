package dev.kyoki.unbound.worldgen;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import net.minecraft.registry.Registries;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.gen.GenerationStep;
import net.minecraft.world.gen.feature.*;

/**
 * Registration and selection evidence only. Indices belong to this snapshot.
 * A missing key denotes an inline entry. A missing recipe always has a reason.
 * No registry, generator or world reference escapes the capture.
 */
public record ExtensionInventory(String dimension, List<String> biomes, List<Node> nodes, List<Assignment> assignments) {
    public ExtensionInventory {
        biomes = List.copyOf(biomes);
        nodes = List.copyOf(nodes);
        assignments = List.copyOf(assignments);
    }

    public record Assignment(int biome, int step, int index, int node, Integer recipe, String seedKey, String reason) { }
    public record Edge(String branch, int node) { }
    public record Node(String key, String configured, String implementation, List<String> modifiers, List<Edge> children) {
        public Node {
            modifiers = List.copyOf(modifiers);
            children = List.copyOf(children);
        }
    }

    // The native indexer groups equal placements by step. Keep the original slot and
    // key separately, including when two references share the same execution seed.
    private record Stage(int step, PlacedFeature placed) { }

    static ExtensionInventory capture(String dimension, LogicalChunkGenerator generator,
                                      List<? extends RegistryEntry<Biome>> biomes,
                                      List<? extends RegistryEntry<PlacedFeature>> registry,
                                      List<ExtensionOreGeneration.Recipe> bound) {
        var rejected = new HashMap<Stage, String>();
        var current = ExtensionOreGeneration.discover(generator, biomes,
                failure -> rejected.put(new Stage(failure.step(), failure.placed()), failure.reason()));
        if (current.size() != bound.size()) throw new IllegalStateException("Extension plan size changed in " + dimension);
        var selected = new HashMap<Stage, Integer>();
        for (int i = 0; i < bound.size(); i++) {
            var recipe = bound.get(i);
            if (recipe.placed() != current.get(i).placed() || !recipe.equals(current.get(i)))
                throw new IllegalStateException("Stale extension recipe " + i + " in " + dimension);
            selected.put(new Stage(recipe.step(), recipe.placed()), i);
        }

        var graph = new Graph(registry);
        var slots = new ArrayList<Assignment>();
        var sources = new ArrayList<String>();
        for (var biome : biomes) {
            int source = sources.size();
            sources.add(Objects.requireNonNullElse(key(biome), "<inline>"));
            var flat = generator.superflat();
            Map<RegistryEntry<PlacedFeature>, Integer> delayed = flat == null ? Map.of() : flat.delayedLayers(biome);
            var steps = generator.getGenerationSettings(biome).getFeatures();
            for (int step = 0; step < steps.size(); step++) {
                int index = 0;
                for (var entry : steps.get(step)) {
                    var stage = new Stage(step, entry.value());
                    Integer recipe = selected.get(stage);
                    String reason = null, seedKey = null;
                    if (recipe != null) {
                        seedKey = Objects.toString(bound.get(recipe).id(), null);
                    } else {
                        reason = rejected.get(stage);
                        if (step == GenerationStep.Feature.TOP_LAYER_MODIFICATION.ordinal()
                                && delayed.containsKey(entry) && ExtensionOreGeneration.MISSING_KEY.equals(reason))
                            reason = "authored Superflat layer " + delayed.get(entry) + " (source band only)";
                        if (reason == null && !generator.authoredExtensionBiomes())
                            reason = generator.extensionTwisting() ? "outside verified Nether twisting vine and earlier extension policies"
                                    : generator.extensionDeltas() ? "outside verified Nether delta and earlier extension policies"
                                    : generator.extensionFungi() ? "outside verified Nether fungus and earlier extension policies"
                                    : generator.extensionVines() ? "outside ore, glowstone, spring, fire, mushroom, flora, pillar and vine policy"
                                    : generator.extensionPillars() ? "outside ore, glowstone, spring, fire, mushroom, flora and pillar policy"
                                    : generator.extensionFlora() ? "outside ore, glowstone, spring, fire, mushroom and flora policy"
                                    : generator.extensionMushrooms() ? "outside ore, glowstone, spring, fire and mushroom policy"
                                    : generator.extensionFire() ? "outside ore, glowstone, spring and fire policy"
                                    : generator.extensionSprings() ? "outside ore, glowstone and spring policy"
                                    : generator.extensionGlowstone() ? "outside ore and glowstone policy" : "legacy ore-only policy";
                        if (reason == null) throw new IllegalStateException("Unaccounted extension assignment in " + dimension);
                    }
                    slots.add(new Assignment(source, step, index++, graph.index(entry), recipe, seedKey, reason));
                }
            }
        }
        return new ExtensionInventory(dimension, sources, graph.nodes(), slots);
    }

    private static String key(RegistryEntry<?> entry) {
        return entry.getKey().map(k -> k.getValue().toString()).orElse(null);
    }

    /** Visit known child slots without calling arbitrary feature code or recursively expanding shared subgraphs. */
    private static final class Graph {
        private final List<RegistryEntry<PlacedFeature>> entries = new ArrayList<>();
        private final HashMap<String, Integer> named = new HashMap<>();
        private final IdentityHashMap<RegistryEntry<PlacedFeature>, Integer> inline = new IdentityHashMap<>();

        Graph(List<? extends RegistryEntry<PlacedFeature>> registry) {
            entries.addAll(registry);
            entries.sort(Comparator.comparing(ExtensionInventory::key));
            for (int i = 0; i < entries.size(); i++) {
                String id = Objects.requireNonNull(key(entries.get(i)));
                if (named.put(id, i) != null) throw new IllegalStateException("Duplicate placement key " + id);
            }
        }

        int index(RegistryEntry<PlacedFeature> entry) {
            String id = key(entry);
            if (id == null) return inline.computeIfAbsent(entry, child -> {
                entries.add(child);
                return entries.size() - 1;
            });
            Integer index = named.get(id);
            if (index == null || entries.get(index).value() != entry.value())
                throw new IllegalStateException("Missing or stale placed feature " + id);
            return index;
        }

        List<Node> nodes() {
            var result = new ArrayList<Node>();
            // Child discovery can append inline entries. Even a back edge just references an existing node.
            for (int i = 0; i < entries.size(); i++) {
                var entry = entries.get(i);
                var placed = entry.value();
                var configured = placed.feature().value();
                var children = new ArrayList<Edge>();
                var config = configured.config();
                if (config instanceof RandomPatchFeatureConfig patch) {
                    children.add(new Edge("patch", index(patch.feature())));
                } else if (config instanceof RandomFeatureConfig selector) {
                    for (var branch : selector.features)
                        children.add(new Edge("choice/" + children.size(), index(branch.feature)));
                    children.add(new Edge("default", index(selector.defaultFeature)));
                } else if (config instanceof SimpleRandomFeatureConfig selector) {
                    for (var child : selector.features) children.add(new Edge("choice/" + children.size(), index(child)));
                } else if (config instanceof RandomBooleanFeatureConfig selector) {
                    children.add(new Edge("true", index(selector.featureTrue)));
                    children.add(new Edge("false", index(selector.featureFalse)));
                } else if (config instanceof VegetationPatchFeatureConfig vegetation) {
                    children.add(new Edge("vegetation", index(vegetation.vegetationFeature)));
                } else if (config instanceof RootSystemFeatureConfig roots) {
                    children.add(new Edge("root", index(roots.feature)));
                }
                var modifiers = placed.placementModifiers().stream()
                        .map(m -> Objects.toString(Registries.PLACEMENT_MODIFIER_TYPE.getId(m.getType()), "<unregistered>"))
                        .toList();
                result.add(new Node(key(entry), key(placed.feature()),
                        Objects.toString(Registries.FEATURE.getId(configured.feature()), "<unregistered>"), modifiers, children));
            }
            return result;
        }
    }
}
