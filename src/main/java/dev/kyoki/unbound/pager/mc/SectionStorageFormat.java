package dev.kyoki.unbound.pager.mc;

import com.google.gson.JsonParser;
import dev.kyoki.unbound.frame.AtomicFiles;
import dev.kyoki.unbound.spatial.CoordinateIdentity;
import dev.kyoki.unbound.spatial.FrameConstants;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/** Versioned fresh-world layouts, independent of worldgen output. */
final class SectionStorageFormat {
    static final String MARKER = "unbound-sections.json";
    private static final int LEGACY_SECTIONS = 2;
    private static final int COMPACT_SECTIONS = 3;
    private static final int COMPACT_SLABS = 4;
    static final String DIRECTORY = "unbound-sections-v2";
    static final String SLAB_DIRECTORY = "unbound-slabs-v4";
    private static final ConcurrentHashMap<Path, Opened> OPENED = new ConcurrentHashMap<>();

    private record Opened(CoordinateIdentity identity, int version, Window window) {
        boolean canonical() { return version == LEGACY_SECTIONS || version == COMPACT_SECTIONS; }
        Optional<Window> sectionWindow() { return canonical() ? Optional.of(window) : Optional.empty(); }
    }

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

    static boolean enabled(Path dimension) {
        var opened = OPENED.get(owner(dimension));
        return opened != null && opened.canonical();
    }

    static synchronized Optional<Window> open(Path dimension, CoordinateIdentity identity) throws IOException {
        return layout(dimension, identity).sectionWindow();
    }

    private static Opened layout(Path dimension, CoordinateIdentity identity) throws IOException {
        Path owner = owner(dimension);
        var known = OPENED.get(owner);
        if (known != null) {
            if (known.identity() != identity) throw new IOException("Coordinate identity changed after storage opened: " + owner);
            return known;
        }
        Path marker = owner.resolve(MARKER);
        Opened opened;
        if (Files.exists(marker)) {
            try {
                var json = JsonParser.parseString(Files.readString(marker)).getAsJsonObject();
                int version = json.get("format").getAsBigDecimal().intValueExact();
                if (version != sectionVersion(identity) && !(version == COMPACT_SLABS && identity == CoordinateIdentity.COMPACT_NUMERIC))
                    throw new IllegalArgumentException("Storage layout does not match the dimension's coordinate identity");
                var window = new Window(json.get("bottomY").getAsBigDecimal().intValueExact(), json.get("height").getAsBigDecimal().intValueExact());
                opened = new Opened(identity, version, window);
            } catch (RuntimeException invalid) { throw new IOException("Invalid UNBOUND storage marker at " + marker, invalid); }
        } else {
            if (identity == CoordinateIdentity.COMPACT_NUMERIC) throw new IOException("Missing compact storage layout: " + owner);
            opened = new Opened(identity, 0, null);
        }
        OPENED.put(owner, opened);
        return opened;
    }

    static synchronized void enable(Path dimension, int bottomY, int height, CoordinateIdentity identity) throws IOException {
        enable(dimension, new Opened(identity, sectionVersion(identity), new Window(bottomY, height)));
    }

    static synchronized void enableCompactSlabs(Path dimension, int bottomY, int height) throws IOException {
        enable(dimension, new Opened(CoordinateIdentity.COMPACT_NUMERIC, COMPACT_SLABS, new Window(bottomY, height)));
    }

    private static void enable(Path dimension, Opened requested) throws IOException {
        Path owner = owner(dimension);
        if (Files.exists(owner.resolve(MARKER))) {
            if (!layout(owner, requested.identity()).equals(requested))
                throw new IOException("Storage layout or native window is already configured differently: " + owner);
            return;
        }
        if (OPENED.containsKey(owner)) throw new IOException("Cannot opt in after legacy storage has opened");
        if (requested.identity() == CoordinateIdentity.COMPACT_NUMERIC
                && (Files.exists(owner.resolve(DIRECTORY)) || Files.exists(owner.resolve(SLAB_DIRECTORY)))) {
            throw new IOException("Existing compact data has no layout marker: " + owner);
        }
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
        Window window = requested.window();
        AtomicFiles.write(owner.resolve(MARKER), "{\"format\":" + requested.version()
                + ",\"bottomY\":" + window.bottomY() + ",\"height\":" + window.height() + "}\n");
        OPENED.put(owner, requested);
    }

    private static int sectionVersion(CoordinateIdentity identity) {
        // Older readers reject this marker before opening the isolated compact-region files.
        return identity == CoordinateIdentity.LEGACY ? LEGACY_SECTIONS : COMPACT_SECTIONS;
    }
}
