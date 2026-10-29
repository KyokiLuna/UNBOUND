package dev.kyoki.unbound.state;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** The position-bearing-state rules, loaded from {@code data/unbound/position_rules.json} (the contract Phase 3 tests against). */
public final class PositionRules {
    public record IntFlat(String x, String y, String z) {}

    public static final PositionRules INSTANCE = load();

    public final List<String> doubleListKeys = new ArrayList<>();
    public final List<IntFlat> intFlat = new ArrayList<>();
    public final List<String> blockPosCompoundKeys = new ArrayList<>();
    public final List<String> globalPosKeys = new ArrayList<>();
    public final Set<String> brainGlobalPosMemories = new LinkedHashSet<>();
    public final List<IntFlat> structureIntFlat = new ArrayList<>();
    public final List<String> tickKeys = new ArrayList<>();
    public final Set<String> allRuleKeys = new LinkedHashSet<>();
    public final Set<String> benignKeys = new LinkedHashSet<>();
    public final Set<String> noiseAndPartKeys = new LinkedHashSet<>();
    public String brainKey = "Brain", listenerKey = "listener", cursorsKey = "cursors", cursorField = "pos";

    private static PositionRules load() {
        try (InputStream in = PositionRules.class.getResourceAsStream("/data/unbound/position_rules.json")) {
            if (in == null) throw new IllegalStateException("position_rules.json missing");
            JsonObject root = new Gson().fromJson(new InputStreamReader(in, StandardCharsets.UTF_8), JsonObject.class);
            PositionRules r = new PositionRules();
            for (var el : root.getAsJsonArray("deep")) {
                JsonObject o = el.getAsJsonObject();
                switch (o.get("kind").getAsString()) {
                    case "double_list3" -> { String k = o.get("key").getAsString(); r.doubleListKeys.add(k); r.allRuleKeys.add(k); }
                    case "int_flat" -> {
                        var a = o.getAsJsonArray("keys");
                        r.intFlat.add(new IntFlat(a.get(0).getAsString(), a.get(1).getAsString(), a.get(2).getAsString()));
                        a.forEach(k -> r.allRuleKeys.add(k.getAsString()));
                    }
                    case "blockpos_compound" -> o.getAsJsonArray("keys").forEach(k -> { r.blockPosCompoundKeys.add(k.getAsString()); r.allRuleKeys.add(k.getAsString()); });
                    case "globalpos" -> o.getAsJsonArray("keys").forEach(k -> { r.globalPosKeys.add(k.getAsString()); r.allRuleKeys.add(k.getAsString()); });
                    case "brain" -> {
                        r.brainKey = o.get("key").getAsString(); r.allRuleKeys.add(r.brainKey);
                        o.getAsJsonArray("globalpos_memories").forEach(k -> r.brainGlobalPosMemories.add(k.getAsString()));
                    }
                    case "vibration_listener" -> { r.listenerKey = o.get("key").getAsString(); r.allRuleKeys.add(r.listenerKey); }
                    case "list_of_intarray_at" -> { r.cursorsKey = o.get("key").getAsString(); r.cursorField = o.get("field").getAsString(); r.allRuleKeys.add(r.cursorsKey); }
                    case "be_root_xyz" -> { r.allRuleKeys.add("x"); r.allRuleKeys.add("y"); r.allRuleKeys.add("z"); }
                    default -> throw new IllegalStateException("unknown rule kind " + o.get("kind"));
                }
            }
            root.getAsJsonObject("tick_entries").getAsJsonArray("keys").forEach(k -> r.tickKeys.add(k.getAsString()));
            for (var g : root.getAsJsonObject("structure").getAsJsonArray("int_flat")) {
                var a = g.getAsJsonArray();
                r.structureIntFlat.add(new IntFlat(a.get(0).getAsString(), a.get(1).getAsString(), a.get(2).getAsString()));
            }
            root.getAsJsonArray("benign").forEach(k -> r.benignKeys.add(k.getAsString()));
            root.getAsJsonArray("noise_keys").forEach(k -> r.noiseAndPartKeys.add(k.getAsString()));
            root.getAsJsonArray("compound_parts").forEach(k -> r.noiseAndPartKeys.add(k.getAsString()));
            return r;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private PositionRules() {}
}
