package dev.kyoki.unbound.frame;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Players who were parked when a rebase was interrupted and have not yet been put back. Entries are applied when the player next joins,
 * then removed. One small file per dimension directory.
 */
public final class PlayerReturns {
    public static final String FILE = "unbound-returns.json";

    private final Path file;
    private final Map<UUID, PlayerReturn> full = new LinkedHashMap<>();

    private PlayerReturns(Path dimensionDir) { this.file = dimensionDir.resolve(FILE); }

    public static PlayerReturns load(Path dimensionDir) throws IOException {
        PlayerReturns r = new PlayerReturns(dimensionDir);
        if (Files.exists(r.file)) {
            JsonObject o = new Gson().fromJson(AtomicFiles.read(r.file), JsonObject.class);
            int format = o.has("format") ? o.get("format").getAsInt() : 1;
            if (format != 1 && format != 2) throw new IOException("Unknown player return format " + format);
            for (var e : o.getAsJsonArray("returns")) {
                PlayerReturn pr = PlayerReturn.fromJson(e.getAsJsonObject());
                r.full.put(pr.uuid(), pr);
            }
        }
        return r;
    }

    public synchronized void put(PlayerReturn r) throws IOException { putAll(List.of(r)); }

    /** Publish all resolved rows in one file replacement before dropping their source journal. */
    public synchronized void putAll(Collection<PlayerReturn> rows) throws IOException {
        if (rows.isEmpty()) return;
        var next = new LinkedHashMap<>(full);
        for (PlayerReturn row : rows) next.put(row.uuid(), row);
        replace(next);
    }

    public synchronized Optional<PlayerReturn> get(UUID uuid) {
        return Optional.ofNullable(full.get(uuid));
    }

    /** Acknowledge a row only after its placement is durable. */
    public synchronized void acknowledge(UUID uuid) throws IOException {
        if (!full.containsKey(uuid)) return;
        var next = new LinkedHashMap<>(full);
        next.remove(uuid);
        replace(next);
    }

    public synchronized boolean isEmpty() { return full.isEmpty(); }

    private void replace(Map<UUID, PlayerReturn> next) throws IOException {
        if (next.isEmpty()) {
            AtomicFiles.delete(file);
        } else {
            JsonObject o = new JsonObject();
            o.addProperty("format", 2);
            JsonArray a = new JsonArray();
            for (PlayerReturn row : next.values()) a.add(row.toJson());
            o.add("returns", a);
            AtomicFiles.write(file, new Gson().toJson(o));
        }
        full.clear();
        full.putAll(next);
    }
}
