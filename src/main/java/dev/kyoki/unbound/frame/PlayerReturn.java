package dev.kyoki.unbound.frame;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.kyoki.unbound.gameplay.GameplayAddressPersistence;
import dev.kyoki.unbound.gameplay.PagedValueStore;
import dev.kyoki.unbound.spatial.GameplayPosition;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;

/**
 * The same player placement in both physical frames, with one optional exact logical address.
 * Legacy rows carry only the two physical positions and motion.
 */
public record PlayerReturn(UUID uuid, double[] from, double[] to, float yaw, float pitch,
                           double[] velocity, float fallDistance, String exactAddress) {
    private static final String VALUES = "unbound-return-values";

    public PlayerReturn(UUID uuid, double[] from, double[] to, float yaw, float pitch, double[] velocity, float fallDistance) {
        this(uuid, from, to, yaw, pitch, velocity, fallDistance, null);
    }

    public double[] at(boolean committed) { return committed ? to : from; }

    /** All continuation pages are durable before the caller can publish a journal row. */
    public PlayerReturn withExactPosition(Path dimensionDir, GameplayPosition position) throws IOException {
        byte[] encoded = GameplayAddressPersistence.encode(store(dimensionDir), position);
        return new PlayerReturn(uuid, from, to, yaw, pitch, velocity, fallDistance,
                Base64.getEncoder().encodeToString(encoded));
    }

    public Optional<GameplayPosition> exactPosition(Path dimensionDir) throws IOException {
        if (exactAddress == null) return Optional.empty();
        try {
            return Optional.of(GameplayAddressPersistence.decode(store(dimensionDir), descriptor()));
        } catch (IllegalArgumentException invalid) {
            throw new IOException("Invalid exact return address for " + uuid, invalid);
        }
    }

    void discardExactPosition(Path dimensionDir) throws IOException {
        if (exactAddress != null) GameplayAddressPersistence.discard(store(dimensionDir), descriptor());
    }

    boolean hasPagedPosition() {
        return exactAddress != null && GameplayAddressPersistence.isReference(descriptor());
    }

    private byte[] descriptor() {
        int maxEnvelope = 4 * ((GameplayAddressPersistence.INLINE_BYTES + 2) / 3);
        if (exactAddress.length() > maxEnvelope) throw new IllegalArgumentException("Oversized player return descriptor");
        return Base64.getDecoder().decode(exactAddress);
    }

    /** Retain the published descriptor when a journal row is copied to the login mailbox. */
    public PlayerReturn resolved(boolean committed) {
        double[] selected = at(committed);
        return new PlayerReturn(uuid, selected, selected, yaw, pitch, velocity, fallDistance, exactAddress);
    }

    private static PagedValueStore store(Path dimensionDir) {
        return new PagedValueStore(dimensionDir.resolve(VALUES));
    }

    JsonObject toJson() {
        JsonObject o = new JsonObject();
        o.addProperty("uuid", uuid.toString());
        o.add("from", arr(from)); o.add("to", arr(to)); o.add("velocity", arr(velocity));
        if (exactAddress != null) o.addProperty("exactAddress", exactAddress);
        o.addProperty("yaw", yaw); o.addProperty("pitch", pitch); o.addProperty("fall", fallDistance);
        return o;
    }

    static PlayerReturn fromJson(JsonObject o) {
        return new PlayerReturn(UUID.fromString(o.get("uuid").getAsString()), arr(o.getAsJsonArray("from")), arr(o.getAsJsonArray("to")),
                o.get("yaw").getAsFloat(), o.get("pitch").getAsFloat(), arr(o.getAsJsonArray("velocity")),
                o.get("fall").getAsFloat(), o.has("exactAddress") ? o.get("exactAddress").getAsString() : null);
    }

    private static JsonArray arr(double[] a) { JsonArray j = new JsonArray(); for (double d : a) j.add(d); return j; }
    private static double[] arr(JsonArray j) { double[] a = new double[j.size()]; for (int i = 0; i < a.length; i++) a[i] = j.get(i).getAsDouble(); return a; }
}
