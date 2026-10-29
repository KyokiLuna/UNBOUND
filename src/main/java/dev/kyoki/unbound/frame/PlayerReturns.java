package dev.kyoki.unbound.frame;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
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
            for (var e : o.getAsJsonArray("returns")) { PlayerReturn pr = PlayerReturn.fromJson(e.getAsJsonObject()); r.full.put(pr.uuid(), pr); }
        }
        return r;
    }

    public synchronized void put(PlayerReturn r) throws IOException { full.put(r.uuid(), r); save(); }

    public synchronized Optional<PlayerReturn> take(UUID uuid) throws IOException {
        PlayerReturn r = full.remove(uuid);
        if (r != null) save();
        return Optional.ofNullable(r);
    }

    public synchronized boolean isEmpty() { return full.isEmpty(); }

    private void save() throws IOException {
        if (full.isEmpty()) { AtomicFiles.delete(file); return; }
        JsonObject o = new JsonObject();
        JsonArray a = new JsonArray();
        for (PlayerReturn r : full.values()) a.add(r.toJson());
        o.add("returns", a);
        AtomicFiles.write(file, new Gson().toJson(o));
    }
}
