package dev.kyoki.unbound.perf;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import net.fabricmc.loader.api.FabricLoader;

/** Test-only admission at the existing request boundary; the driver stops the idle peer JVM. */
public final class ParityRuntimeControl {
    private final String role, side, nonce;
    private final Path directory, output;
    private final JsonObject description;
    private final boolean parkAtBoundary;
    private String waiting, active;
    private long serial, completed;

    private ParityRuntimeControl(String role, String side, String nonce, Path directory, Path output, JsonObject description, boolean parkAtBoundary) {
        this.role = role; this.side = side; this.directory = directory; this.output = output;
        this.nonce = nonce;
        this.description = description.deepCopy();
        this.parkAtBoundary = parkAtBoundary;
    }

    public static ParityRuntimeControl create(String role, Path output) {
        String side = System.getProperty("unbound.perf.side", "paired");
        if (!List.of("paired", "vanilla", "unbound").contains(side)) throw new IllegalArgumentException("Invalid parity runtime side");
        boolean nativeControl = Boolean.getBoolean("unbound.perf.nativeControl");
        if (nativeControl != side.equals("vanilla")) throw new IllegalStateException("Native side requires the isolated native-control boot");
        String control = System.getProperty("unbound.perf.controlDir", "");
        String nonce = System.getProperty("unbound.perf.nonce", "");
        if (!side.equals("paired") && (control.isBlank() || nonce.isBlank())) throw new IllegalStateException("Single-side parity requires driver admission and a fresh nonce");
        var loader = FabricLoader.getInstance();
        var description = new JsonObject();
        description.addProperty("role", role); description.addProperty("side", side);
        description.addProperty("profile", nativeControl ? "native-no-production-transforms" : "production-unbound");
        description.addProperty("pid", ProcessHandle.current().pid());
        description.addProperty("heap_max_bytes", Runtime.getRuntime().maxMemory());
        description.addProperty("java_version", System.getProperty("java.version"));
        description.addProperty("processors", Runtime.getRuntime().availableProcessors());
        description.addProperty("minecraft_code_source", net.minecraft.world.World.class.getProtectionDomain().getCodeSource().getLocation().toString());
        description.addProperty("jvm_arguments", ManagementFactory.getRuntimeMXBean().getInputArguments().toString());
        var mods = new JsonObject();
        loader.getAllMods().stream().sorted(java.util.Comparator.comparing(mod -> mod.getMetadata().getId()))
                .forEach(mod -> mods.addProperty(mod.getMetadata().getId(), mod.getMetadata().getVersion().getFriendlyString()));
        description.add("loaded_mods", mods);
        boolean production = loader.isModLoaded("unbound");
        description.addProperty("production_mod_loaded", production);
        if (nativeControl) {
            if (production) throw new IllegalStateException("Clean native boot loaded the production mod");
            for (String resource : List.of("unbound.mixins.json", "unbound.worldgen.mixins.json", "unbound.pager.mixins.json",
                    "unbound.frame.mixins.json", "unbound.gameplay.mixins.json", "unbound.accesswidener",
                    "data/unbound/dimension/overworld.json"))
                if (ParityRuntimeControl.class.getClassLoader().getResource(resource) != null)
                    throw new IllegalStateException("Production resource leaked into clean native boot: " + resource);
            description.addProperty("production_mixins", false);
            description.addProperty("production_initializers", false);
            description.addProperty("production_access_widener", false);
        } else if (!production) throw new IllegalStateException("Production benchmark side did not load UNBOUND");
        else {
            description.addProperty("production_mixins", true);
            description.addProperty("production_initializers", true);
            description.addProperty("production_access_widener", true);
        }
        return new ParityRuntimeControl(role, side, nonce, side.equals("paired") ? null : Path.of(control).toAbsolutePath(),
                output.toAbsolutePath(), description, !side.equals("paired"));
    }

    // Pure filesystem protocol constructor for the focused test; no Minecraft launch is needed.
    ParityRuntimeControl(String side, Path directory, Path output) {
        this(side, directory, output, false);
    }
    ParityRuntimeControl(String side, Path directory, Path output, boolean parkAtBoundary) {
        this("test", side, "test-nonce", directory, output, new JsonObject(), parkAtBoundary);
    }

    public boolean single() { return !side.equals("paired"); }
    public String side() { return side; }
    public JsonObject describe() { return description.deepCopy(); }

    public static String key(String profile, String mode, int view, int simulation, int sample) {
        return profile + "/" + mode + "/" + view + "/" + simulation + "/" + sample;
    }

    /** Poll only before starting the unchanged timer. No request may start on a stale grant. */
    public synchronized boolean acquire(String profile, String mode, int view, int simulation, int sample) {
        if (!single()) return true;
        if (active != null) throw new IllegalStateException("A parity request is already active");
        String key = key(profile, mode, view, simulation, sample);
        try {
            if (!key.equals(waiting)) {
                waiting = key;
                JsonObject state = state("waiting", key); state.add("runtime_control", describe());
                write(directory.resolve("state.json"), state);
            }
            while (true) {
                JsonObject grant = grant();
                if (grant != null && nonce.equals(grant.get("nonce").getAsString()) && "abort".equals(grant.get("key").getAsString()))
                    throw new IllegalStateException("Parity driver aborted the isolated runtime");
                if (grant != null && nonce.equals(grant.get("nonce").getAsString()) && key.equals(grant.get("key").getAsString())) {
                    long requested = grant.get("serial").getAsLong();
                    if (requested > completed) {
                        active = key; serial = requested;
                        write(directory.resolve("state.json"), state("running", key));
                        return true;
                    }
                }
                if (!parkAtBoundary) return false;
                park();
            }
        } catch (IOException failure) { throw new UncheckedIOException(failure); }
    }

    /** Call only after the real endpoint and the atomic raw checkpoint are complete. */
    public synchronized void completed(String profile, String mode, int view, int simulation, int sample) {
        if (!single()) return;
        String key = key(profile, mode, view, simulation, sample);
        if (!key.equals(active)) throw new IllegalStateException("Parity completion does not own the active grant");
        try {
            JsonObject ack = state("completed", key); ack.addProperty("serial", serial);
            active = null; completed = serial;
            write(directory.resolve("state.json"), ack);
            write(directory.resolve("ack.json"), ack);
            // The server/render thread cannot submit more idle work after acknowledging. A newer
            // grant releases it; the driver SIGSTOPs all remaining JVM workers before running the peer.
            while (parkAtBoundary) {
                var next = grant();
                if (next != null && nonce.equals(next.get("nonce").getAsString()) && next.get("serial").getAsLong() > completed) break;
                park();
            }
        } catch (IOException failure) { throw new UncheckedIOException(failure); }
    }

    private JsonObject grant() throws IOException {
        Path path = directory.resolve("grant.json");
        return Files.exists(path) ? JsonParser.parseString(Files.readString(path)).getAsJsonObject() : null;
    }

    private static void park() {
        try { Thread.sleep(10); }
        catch (InterruptedException failure) { Thread.currentThread().interrupt(); throw new IllegalStateException("Interrupted parity admission", failure); }
    }

    private JsonObject state(String state, String key) {
        var value = new JsonObject(); value.addProperty("state", state); value.addProperty("key", key);
        value.addProperty("role", role); value.addProperty("side", side); value.addProperty("pid", ProcessHandle.current().pid());
        value.addProperty("nonce", nonce);
        value.addProperty("output", output.toString()); value.addProperty("epoch_ms", System.currentTimeMillis());
        return value;
    }

    private static void write(Path path, JsonObject value) throws IOException {
        Files.createDirectories(path.getParent());
        Path temporary = path.resolveSibling(path.getFileName() + ".tmp");
        Files.writeString(temporary, value.toString());
        Files.move(temporary, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    }
}
