package dev.kyoki.unbound.frame;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.UUID;

/**
 * Where one player goes when a rebase finishes: the same logical spot expressed in both frames, so recovery can pick the one that matches
 * whichever frame survived. Motion is kept so a falling player keeps falling (and keeps the fall damage it was owed).
 */
public record PlayerReturn(UUID uuid, double[] from, double[] to, float yaw, float pitch, double[] velocity, float fallDistance) {
    public double[] at(boolean committed) { return committed ? to : from; }

    JsonObject toJson() {
        JsonObject o = new JsonObject();
        o.addProperty("uuid", uuid.toString());
        o.add("from", arr(from)); o.add("to", arr(to)); o.add("velocity", arr(velocity));
        o.addProperty("yaw", yaw); o.addProperty("pitch", pitch); o.addProperty("fall", fallDistance);
        return o;
    }

    static PlayerReturn fromJson(JsonObject o) {
        return new PlayerReturn(UUID.fromString(o.get("uuid").getAsString()), arr(o.getAsJsonArray("from")), arr(o.getAsJsonArray("to")),
                o.get("yaw").getAsFloat(), o.get("pitch").getAsFloat(), arr(o.getAsJsonArray("velocity")), o.get("fall").getAsFloat());
    }

    private static JsonArray arr(double[] a) { JsonArray j = new JsonArray(); for (double d : a) j.add(d); return j; }
    private static double[] arr(JsonArray j) { double[] a = new double[j.size()]; for (int i = 0; i < a.length; i++) a[i] = j.get(i).getAsDouble(); return a; }
}
