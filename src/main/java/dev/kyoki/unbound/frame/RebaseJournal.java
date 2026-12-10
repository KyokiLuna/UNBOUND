package dev.kyoki.unbound.frame;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Written (atomically) before the first visible step of a rebase and deleted after the last. Its presence at startup means a rebase was
 * interrupted. It does not say how far it got: the frame file is the single commit point, so whichever of {@code from}/{@code to} the frame
 * file holds decides which side of the pivot the world is on.
 */
public record RebaseJournal(String id, FrameState from, FrameState to, List<PlayerReturn> players, List<Long> forcedFrom, List<Long> forcedTo) {
    public static final String FILE = "unbound-rebase-journal.json";

    public static Optional<RebaseJournal> read(Path dimensionDir) throws IOException {
        Path f = dimensionDir.resolve(FILE);
        if (!Files.exists(f)) return Optional.empty();
        JsonObject o = new Gson().fromJson(AtomicFiles.read(f), JsonObject.class);
        int format = o.get("format").getAsInt();
        if (format != 1 && format != 2) throw new IOException("Unknown rebase journal format " + format);
        List<PlayerReturn> players = new ArrayList<>();
        for (var e : o.getAsJsonArray("players")) players.add(PlayerReturn.fromJson(e.getAsJsonObject()));
        return Optional.of(new RebaseJournal(o.get("id").getAsString(), FrameState.fromJson(o.get("from").getAsString(), dimensionDir),
                FrameState.fromJson(o.get("to").getAsString(), dimensionDir), players, longs(o.getAsJsonArray("forcedFrom")), longs(o.getAsJsonArray("forcedTo"))));
    }

    public void write(Path dimensionDir) throws IOException {
        JsonObject o = new JsonObject();
        o.addProperty("format", 2);
        o.addProperty("id", id);
        o.addProperty("from", from.toJson(dimensionDir));
        o.addProperty("to", to.toJson(dimensionDir));
        JsonArray p = new JsonArray();
        for (PlayerReturn r : players) p.add(r.toJson());
        o.add("players", p);
        o.add("forcedFrom", longs(forcedFrom));
        o.add("forcedTo", longs(forcedTo));
        AtomicFiles.write(dimensionDir.resolve(FILE), new Gson().toJson(o));
    }

    public static void delete(Path dimensionDir) throws IOException { AtomicFiles.delete(dimensionDir.resolve(FILE)); }

    private static JsonArray longs(List<Long> l) { JsonArray a = new JsonArray(); for (long v : l) a.add(v); return a; }
    private static List<Long> longs(JsonArray a) { List<Long> l = new ArrayList<>(); for (var e : a) l.add(e.getAsLong()); return l; }
}
