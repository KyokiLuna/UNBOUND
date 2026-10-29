package dev.kyoki.unbound.state;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;
import net.minecraft.Bootstrap;
import net.minecraft.SharedConstants;
import net.minecraft.registry.Registries;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** P3.1: the position-bearing-state registry classifies 100% of vanilla EntityType and BlockEntityType ids. */
class PositionRegistryCoverageTest {
    private static JsonObject registry;
    private static JsonObject scan;

    @BeforeAll static void boot() {
        SharedConstants.createGameVersion();
        Bootstrap.initialize();
        registry = read("/data/unbound/position_registry.json");
        scan = read("/data/unbound/position_scan.json");
    }

    private static JsonObject read(String path) {
        return new Gson().fromJson(new InputStreamReader(PositionRegistryCoverageTest.class.getResourceAsStream(path), StandardCharsets.UTF_8), JsonObject.class);
    }

    @Test void everyRegisteredEntityTypeIsClassifiedWithEvidence() {
        List<String> missing = new ArrayList<>();
        int checked = 0;
        for (var id : Registries.ENTITY_TYPE.getIds()) {
            checked++;
            var entry = registry.getAsJsonObject("entities").getAsJsonObject(id.getPath());
            if (!id.getNamespace().equals("minecraft") || entry == null) { missing.add(id.toString()); continue; }
            assertTrue(Set.of("none", "universal", "specific").contains(entry.get("classification").getAsString()), id.toString());
            assertFalse(entry.get("evidence").getAsString().isBlank(), id + " has no evidence");
            if (entry.get("classification").getAsString().equals("specific")) assertTrue(entry.getAsJsonArray("rules").size() > 0, id.toString());
        }
        assertTrue(missing.isEmpty(), "entity types missing from position_registry.json (rerun scripts/position_scan.py after reviewing): " + missing);
        assertEquals(Registries.ENTITY_TYPE.getIds().size(), registry.getAsJsonObject("entities").size(), "registry lists types the game does not have");
        assertTrue(checked >= 100, "suspiciously few entity types: " + checked);
    }

    @Test void everyRegisteredBlockEntityTypeIsClassifiedWithEvidence() {
        List<String> missing = new ArrayList<>();
        for (var id : Registries.BLOCK_ENTITY_TYPE.getIds()) {
            var entry = registry.getAsJsonObject("block_entities").getAsJsonObject(id.getPath());
            if (!id.getNamespace().equals("minecraft") || entry == null) { missing.add(id.toString()); continue; }
            assertFalse(entry.get("evidence").getAsString().isBlank(), id + " has no evidence");
        }
        assertTrue(missing.isEmpty(), "block entity types missing from position_registry.json: " + missing);
        assertEquals(Registries.BLOCK_ENTITY_TYPE.getIds().size(), registry.getAsJsonObject("block_entities").size());
    }

    @Test void noScannedNbtKeyIsUnreviewed() {
        assertEquals(0, registry.getAsJsonObject("unreviewed").size(), "unreviewed NBT keys: " + registry.getAsJsonObject("unreviewed"));
        var allowed = new TreeSet<String>();
        allowed.addAll(PositionRules.INSTANCE.allRuleKeys);
        allowed.addAll(PositionRules.INSTANCE.benignKeys);
        allowed.addAll(PositionRules.INSTANCE.noiseAndPartKeys);
        var unknown = new TreeSet<String>();
        for (String kind : new String[]{"entities", "block_entities"}) {
            for (var e : scan.getAsJsonObject(kind).entrySet()) {
                for (var k : e.getValue().getAsJsonObject().getAsJsonArray("keys")) if (!allowed.contains(k.getAsString())) unknown.add(e.getKey() + ":" + k.getAsString());
            }
        }
        assertTrue(unknown.isEmpty(), "keys neither rule nor reviewed-benign: " + unknown);
    }

    @Test void everyPositionalMemoryModuleIsCoveredByTheBrainRule() {
        var memories = scan.getAsJsonObject("memory_modules");
        var covered = PositionRules.INSTANCE.brainGlobalPosMemories;
        var missing = new TreeSet<String>();
        for (var e : memories.entrySet()) {
            var m = e.getValue().getAsJsonObject();
            if (m.get("persistent").getAsBoolean() && m.get("positional").getAsBoolean() && !covered.contains(e.getKey())) missing.add(e.getKey());
        }
        assertTrue(missing.isEmpty(), "persistent positional Brain memories without a rewrite rule: " + missing);
        for (String c : covered) assertTrue(memories.has(c) && memories.getAsJsonObject(c).get("positional").getAsBoolean(), "rule names a non-positional memory: " + c);
    }

    @Test void everyStructureKeyIsEitherARuleOrReviewed() {
        var positional = new TreeSet<>(java.util.Set.of("BB", "Entrances", "ChunkX", "ChunkZ", "PosX", "PosY", "PosZ", "TPX", "TPY", "TPZ", "source_x", "source_z", "references", "junctions", "Children"));
        var rules = new Gson().fromJson(new InputStreamReader(getClass().getResourceAsStream("/data/unbound/position_rules.json"), StandardCharsets.UTF_8), JsonObject.class);
        var structure = rules.getAsJsonObject("structure");
        assertTrue(structure.getAsJsonArray("box_int_array6").toString().contains("BB"));
        assertTrue(structure.getAsJsonArray("box_list_int_array6").toString().contains("Entrances"));
        assertTrue(structure.getAsJsonObject("junctions").get("x").getAsString().equals("source_x"));
        // every key the structure scan found that looks like a coordinate must be in the positional set or listed as a non-position
        var notPositions = rules.getAsJsonObject("not_positions").toString();
        var suspicious = new TreeSet<String>();
        for (var e : scan.getAsJsonObject("structure_keys").entrySet())
            for (var k : e.getValue().getAsJsonArray()) {
                String key = k.getAsString();
                if (key.matches("(?i).*(^|_)(x|z)$|.*pos.*|.*chunk.*|.*box.*|^bb$|.*ground.*|^tp[xyz]$") && !positional.contains(key) && !notPositions.contains("\"" + key + "\"")
                        && !java.util.Set.of("pos_x_unused").contains(key)) suspicious.add(e.getKey() + ":" + key);
            }
        // reviewed: these look coordinate-ish by name but are template-relative or configuration, not saved world positions
        suspicious.removeIf(s -> s.endsWith(":pos") || s.endsWith(":blockPos") || s.endsWith(":position_predicate") || s.endsWith(":ground_level_delta")
                || s.endsWith(":source_ground_y") || s.endsWith(":delta_y") || s.endsWith(":location") || s.endsWith(":location_predicate")
                || s.endsWith(":project_start_to_heightmap") || s.endsWith(":start_height") || s.endsWith(":max_distance_from_center") || s.endsWith(":HPos") || s.endsWith(":projection"));
        assertTrue(suspicious.isEmpty(), "structure keys that look positional but are unreviewed: " + suspicious);
    }

    private static final class Set { static <T> java.util.Set<T> of(T... t) { return java.util.Set.of(t); } }
}
