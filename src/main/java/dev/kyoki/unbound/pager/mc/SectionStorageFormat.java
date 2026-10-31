package dev.kyoki.unbound.pager.mc;

import com.google.gson.JsonParser;
import dev.kyoki.unbound.frame.AtomicFiles;
import dev.kyoki.unbound.spatial.FrameConstants;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/** Explicit fresh-world opt-in. This version is independent of worldgen output and never converts old slabs. */
final class SectionStorageFormat {
    static final String MARKER = "unbound-sections.json";
    static final int VERSION = 2;
    static final String DIRECTORY = "unbound-sections-v2";
    private static final ConcurrentHashMap<Path, Optional<Window>> OPENED = new ConcurrentHashMap<>();

    record Window(int bottomY, int height) {
        Window {
            if (height <= 0 || Math.floorMod(bottomY, 16) != 0 || Math.floorMod(height, 16) != 0
                    || bottomY < -FrameConstants.Y_WINDOW_HALF_BLOCKS
                    || (long)bottomY + height > FrameConstants.Y_WINDOW_HALF_BLOCKS)
                throw new IllegalArgumentException("Invalid bounded native section window");
        }
        int bottomSection() { return bottomY / 16; }
        int topSection() { return (bottomY + height) / 16; }
    }

    private SectionStorageFormat() { }
    private static Path owner(Path dimension) { return dimension.toAbsolutePath().normalize(); }

    static boolean enabled(Path dimension) { return OPENED.getOrDefault(owner(dimension), Optional.empty()).isPresent(); }

    static synchronized Optional<Window> open(Path dimension) throws IOException {
        Path owner = owner(dimension);
        var known = OPENED.get(owner);
        if (known != null) return known;
        Path marker = owner.resolve(MARKER);
        Optional<Window> value = Optional.empty();
        if (Files.exists(marker)) {
            try {
                var json = JsonParser.parseString(Files.readString(marker)).getAsJsonObject();
                if (json.get("format").getAsBigDecimal().intValueExact() != VERSION) throw new IllegalArgumentException("Unknown canonical section storage format; existing experimental layouts are not converted");
                value = Optional.of(new Window(json.get("bottomY").getAsBigDecimal().intValueExact(), json.get("height").getAsBigDecimal().intValueExact()));
            } catch (RuntimeException invalid) { throw new IOException("Invalid canonical section storage marker at " + marker, invalid); }
        }
        OPENED.put(owner, value);
        return value;
    }

    static synchronized void enable(Path dimension, int bottomY, int height) throws IOException {
        Path owner = owner(dimension);
        Window requested = new Window(bottomY, height);
        if (Files.exists(owner.resolve(MARKER))) {
            if (!open(owner).orElseThrow().equals(requested)) throw new IOException("Canonical window is already configured differently");
            return;
        }
        if (OPENED.containsKey(owner)) throw new IOException("Cannot opt in after legacy storage has opened");
        Path legacy = owner.resolve("unbound-pager");
        if (Files.exists(legacy)) try (var files = Files.walk(legacy)) {
            if (files.anyMatch(path -> path.toString().endsWith(".ubr"))) throw new IOException("Existing slab data is not automatically converted");
        }
        for (String kind : new String[]{"region", "entities", "poi"}) {
            Path nativeDirectory = owner.resolve(kind);
            if (Files.exists(nativeDirectory)) try (var files = Files.walk(nativeDirectory)) {
                if (files.anyMatch(path -> path.toString().endsWith(".mca") || path.toString().endsWith(".mcc")))
                    throw new IOException("Existing native region data is not automatically converted");
            }
        }
        AtomicFiles.write(owner.resolve(MARKER), "{\"format\":" + VERSION + ",\"bottomY\":" + bottomY + ",\"height\":" + height + "}\n");
        OPENED.put(owner, Optional.of(requested));
    }
}
